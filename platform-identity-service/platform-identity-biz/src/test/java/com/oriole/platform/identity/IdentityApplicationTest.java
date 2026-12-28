package com.oriole.platform.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.identity.api.IdentityModels.TechnicianOption;
import com.oriole.platform.identity.service.IdentityService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.springframework.test.context.ActiveProfiles("test")
class IdentityApplicationTest {

    @Autowired
    private TestRestTemplate restTemplate;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private IdentityService identityService;

    @Test
    void healthEndpointIsAvailableAfterApplicationStarts() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/actuator/health", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("status").asText()).isEqualTo("UP");
    }

    @Test
    void bootstrapCreatesAdminAndRbacAndRejectsRepeatedBootstrap() {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.set("X-Bootstrap-Token", "test-bootstrap-token");
        ResponseEntity<JsonNode> created = restTemplate.exchange("/api/identity/bootstrap",
                org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(headers), JsonNode.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody().path("data").path("username").asText()).isEqualTo("test-admin");
        assertThat(created.getBody().path("data").path("roles").get(0).asText()).isEqualTo("SYSTEM_ADMIN");

        ResponseEntity<JsonNode> repeated = restTemplate.exchange("/api/identity/bootstrap",
                org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(headers), JsonNode.class);
        assertThat(repeated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(repeated.getBody().path("code").asInt()).isEqualTo(2111);
    }

    @Test
    void adminCanLoginAndCreateUserAndNonAdminCannotManageUsers() {
        org.springframework.http.HttpHeaders bootstrapHeaders = new org.springframework.http.HttpHeaders();
        bootstrapHeaders.set("X-Bootstrap-Token", "test-bootstrap-token");
        restTemplate.exchange("/api/identity/bootstrap", org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(bootstrapHeaders), JsonNode.class);

        ResponseEntity<JsonNode> login = restTemplate.postForEntity("/api/identity/login",
                java.util.Map.of("username", "test-admin", "password", "TestAdminPassword123!"), JsonNode.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        String adminToken = login.getBody().path("data").path("accessToken").asText();

        org.springframework.http.HttpHeaders adminHeaders = new org.springframework.http.HttpHeaders();
        adminHeaders.setBearerAuth(adminToken);
        ResponseEntity<JsonNode> user = restTemplate.exchange("/api/identity/users",
                org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(java.util.Map.of(
                        "username", "student-1", "password", "StudentPassword123!",
                        "displayName", "测试学生", "email", "student@example.edu"), adminHeaders), JsonNode.class);
        assertThat(user.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(user.getBody().path("data").path("username").asText()).isEqualTo("student-1");

        ResponseEntity<JsonNode> studentLogin = restTemplate.postForEntity("/api/identity/login",
                java.util.Map.of("username", "student-1", "password", "StudentPassword123!"), JsonNode.class);
        String studentToken = studentLogin.getBody().path("data").path("accessToken").asText();
        org.springframework.http.HttpHeaders studentHeaders = new org.springframework.http.HttpHeaders();
        studentHeaders.setBearerAuth(studentToken);
        ResponseEntity<JsonNode> forbidden = restTemplate.exchange("/api/identity/users",
                org.springframework.http.HttpMethod.GET,
                new org.springframework.http.HttpEntity<>(studentHeaders), JsonNode.class);
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(forbidden.getBody().path("code").asInt()).isEqualTo(1231);

        String options = "/api/identity/maintenance-technicians";
        var denied = restTemplate.exchange(options, org.springframework.http.HttpMethod.GET,
                new org.springframework.http.HttpEntity<>(studentHeaders), JsonNode.class);
        assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        var allowed = restTemplate.exchange(options, org.springframework.http.HttpMethod.GET,
                new org.springframework.http.HttpEntity<>(adminHeaders), JsonNode.class);
        assertThat(allowed.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode choices = allowed.getBody().path("data");
        assertThat(choices.size()).isEqualTo(1);
        assertThat(choices.get(0).size()).isEqualTo(2);
        assertThat(choices.get(0).path("id").asLong()).isEqualTo(login.getBody().at("/data/user/id").asLong());
        assertThat(choices.get(0).path("displayName").asText()).isEqualTo("系统管理员");
    }

    @Test
    @Transactional
    void technicianDirectoryFiltersInactiveUsersAndDeduplicatesRoleGrantsAfterCursor() {
        jdbc.update("""
                INSERT INTO identity_users (id, username, password_hash, display_name, status) VALUES
                    (91001, 'worker-a', 'unused', '甲', 'ACTIVE'), (91002, 'disabled', 'unused', '乙', 'DISABLED'),
                    (91003, 'no-grant', 'unused', '丙', 'ACTIVE'), (91004, 'worker-b', 'unused', '丁', 'ACTIVE')
                """);
        jdbc.update("""
                INSERT INTO identity_permissions (code, name)
                SELECT 'maintenance:operate', '维修' WHERE NOT EXISTS
                    (SELECT 1 FROM identity_permissions WHERE code = 'maintenance:operate')
                """);
        jdbc.update("INSERT INTO identity_roles (id, code, name) VALUES (92001, 'REPAIR_A', 'A'), (92002, 'REPAIR_B', 'B')");
        jdbc.update("""
                INSERT INTO identity_role_permissions (role_id, permission_id)
                SELECT r.id, p.id FROM identity_roles r CROSS JOIN identity_permissions p
                WHERE r.id IN (92001, 92002) AND p.code = 'maintenance:operate'
                """);
        jdbc.update("""
                INSERT INTO identity_user_roles (user_id, role_id) VALUES
                    (91001, 92001), (91001, 92002), (91002, 92001), (91004, 92002)
                """);

        assertThat(identityService.listTechnicians(91000)).containsExactly(
                new TechnicianOption(91001, "甲"), new TechnicianOption(91004, "丁"));
        assertThat(identityService.listTechnicians(91001)).containsExactly(new TechnicianOption(91004, "丁"));
        assertThat(identityService.listTechnicians(91004)).isEmpty();
        assertThatThrownBy(() -> identityService.listTechnicians(-1)).isInstanceOf(ServiceException.class);
    }

    @Test
    void internalPermissionCheckRequiresConfiguredToken() {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.set("X-Identity-Internal-Token", "test-internal-token");
        ResponseEntity<JsonNode> response = restTemplate.exchange("/api/identity/permissions/check",
                org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(java.util.Map.of("userId", 1, "permission", "resource:admin"), headers),
                JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().path("code").asInt()).isEqualTo(2214);
    }
}
