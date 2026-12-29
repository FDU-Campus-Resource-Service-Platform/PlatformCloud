package com.oriole.platform;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class IdentityConcurrencyTest extends PlatformApiTest {

    @SpyBean PasswordEncoder encoder;
    @Autowired JdbcTemplate db;

    @Test
    void simultaneousBootstrapProducesOneAdminOneAuditAndOneConflict() throws Exception {
        var bothStarted = new CyclicBarrier(2);
        doAnswer(call -> {
            bothStarted.await(10, TimeUnit.SECONDS);
            return call.callRealMethod();
        }).when(encoder).encode(any());
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(this::initialize);
            var second = pool.submit(this::initialize);
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 2111);
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM identity_users", Integer.class)).isOne();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM support_audit_events WHERE action_code = 'ADMIN_INITIALIZED'
                """, Integer.class)).isOne();
    }

    private int initialize() {
        var headers = new HttpHeaders();
        headers.set("X-Bootstrap-Token", "test-bootstrap-token");
        return http.postForObject(IDENTITY + "/bootstrap", new HttpEntity<>(headers),
                com.fasterxml.jackson.databind.JsonNode.class).path("code").asInt();
    }

    @Test
    void disablingAccountDuringPasswordVerificationPreventsIssuingANewSession() throws Exception {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        var admin = bootstrap();
        var user = account(admin, "student");
        var checked = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        doAnswer(call -> {
            Object match = call.callRealMethod();
            checked.countDown();
            assertThat(resume.await(10, TimeUnit.SECONDS)).isTrue();
            return match;
        }).when(encoder).matches(any(), anyString());
        try (var pool = Executors.newSingleThreadExecutor()) {
            var login = pool.submit(() -> request(null, HttpMethod.POST, IDENTITY + "/login",
                    Map.of("username", "student", "password", PASSWORD)));
            try {
                assertThat(checked.await(10, TimeUnit.SECONDS)).isTrue();
                ok(admin, HttpMethod.PATCH, IDENTITY + "/users/" + user.id(),
                        Map.of("displayName", "学生", "status", "DISABLED"));
            } finally {
                resume.countDown();
            }
            assertThat(login.get(10, TimeUnit.SECONDS).getBody().path("code").asInt()).isEqualTo(2121);
        }
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM identity_sessions WHERE user_id = ? AND revoked_at IS NULL
                """, Integer.class, user.id())).isZero();
    }
}
