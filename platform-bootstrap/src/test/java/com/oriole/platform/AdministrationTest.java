package com.oriole.platform;

import com.oriole.platform.identity.api.IdentityAccess;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AdministrationTest extends PlatformApiTest {

    @Autowired IdentityAccess access;
    @Autowired JdbcTemplate db;

    @Test
    void anotherAdministratorMustBeActiveBeforeTheLastOneLosesAccess() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        var admin = bootstrap();
        long systemRole = StreamSupport.stream(get(admin, IDENTITY + "/roles").spliterator(), false)
                .filter(r -> "SYSTEM_ADMIN".equals(r.get("code").asText()))
                .findFirst().orElseThrow().get("id").asLong();
        String user = IDENTITY + "/users/" + admin.id();
        var disabled = Map.of("displayName", "管理员", "status", "DISABLED");
        assertThat(request(admin, HttpMethod.PATCH, user, disabled).getBody().path("code").asInt()).isEqualTo(2314);
        assertThat(request(admin, HttpMethod.DELETE, user + "/roles/" + systemRole, null)
                .getBody().path("code").asInt()).isEqualTo(2314);
        var successor = account(admin, "successor");
        post(admin, IDENTITY + "/users/" + successor.id() + "/roles/" + systemRole, null);
        ok(successor, HttpMethod.PATCH, user, disabled);
        assertThat(request(admin, HttpMethod.GET, IDENTITY + "/me", null)
                .getBody().path("code").asInt()).isEqualTo(2122);
        assertThat(get(successor, IDENTITY + "/users")).hasSize(2);
    }

    @Test
    void technicianPermissionIsCheckedAgainAndNeverImpliedByAdministratorStatus() {
        var admin = bootstrap();
        var tech = account(admin, "technician", "maintenance:operate");
        assertThat(access.hasExplicitPermission(admin.id(), "maintenance:operate")).isFalse();
        assertThat(access.hasExplicitPermission(tech.id(), "maintenance:operate")).isTrue();
        long role = db.queryForObject("SELECT id FROM identity_roles WHERE code='role_technician'", Long.class);
        ok(admin, HttpMethod.DELETE, IDENTITY + "/users/" + tech.id() + "/roles/" + role, null);
        assertThat(access.hasExplicitPermission(tech.id(), "maintenance:operate")).isFalse();
        assertThat(get(admin, IDENTITY + "/maintenance-technicians")).isEmpty();
    }

    @Test
    void duplicateEmailDoesNotExposeAccountDetailsInResponsesOrAudit() {
        var admin = bootstrap();
        String email = "owner@example.edu";
        String password = "test-sample-password";
        post(admin, IDENTITY + "/users", Map.of("username", "owner", "displayName", "甲",
                "password", password, "email", email));
        var rejected = request(admin, HttpMethod.POST, IDENTITY + "/users",
                Map.of("username", "duplicate", "displayName", "乙", "password", password, "email", email));
        assertThat(rejected.getBody().path("code").asInt()).isEqualTo(2215);
        assertThat(rejected.getBody().toString()).doesNotContain(email, password, "Exception");
        assertThat(get(admin, SUPPORT + "/audit-events?moduleCode=IDENTITY").toString())
                .doesNotContain(email, password, admin.token());
    }
}
