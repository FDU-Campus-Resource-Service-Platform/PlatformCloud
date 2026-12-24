package com.oriole.platform.support;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.test.mock.mockito.MockBean;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SupportApplicationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @MockBean
    private IdentityAuthorizationClient identityClient;

    @Autowired JdbcTemplate db;

    @Test
    void publicationRetriesOnlyCreateOneNotificationAndAudit() {
        String path = "/api/support/internal/publications";
        var headers = new HttpHeaders();
        var audit = Map.of("requestId", "m2-event-1", "moduleCode", "M2", "actionCode", "CANCELLED",
                "outcome", "SUCCESS", "occurredAt", "2026-12-01T10:00:00", "targetId", "booking-1");
        var body = Map.of("notification", Map.of("recipientUserId", 72, "title", "教室预约", "content", "已撤销"),
                "audit", audit);
        assertThat(restTemplate.postForObject(path, body, JsonNode.class).path("code").asInt()).isEqualTo(6411);
        headers.set("X-Platform-Internal-Token", "test-internal-token");
        for (int attempt = 0; attempt < 2; attempt++) {
            var response = restTemplate.postForObject(path, new HttpEntity<>(body, headers), JsonNode.class);
            assertThat(response.path("data").asText()).isEqualTo("m2-event-1");
        }
        var changed = Map.of("notification", Map.of("recipientUserId", 72, "title", "教室预约", "content", "已确认"),
                "audit", audit);
        assertThat(restTemplate.postForObject(path, new HttpEntity<>(changed, headers), JsonNode.class)
                .path("code").asInt()).isEqualTo(6412);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM support_notifications WHERE recipient_user_id=72",
                Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM support_audit_events WHERE request_id='m2-event-1'",
                Integer.class)).isOne();
    }

    @Test
    void healthEndpointIsAvailableAfterApplicationStarts() {
        ResponseEntity<JsonNode> response =
                restTemplate.getForEntity("/actuator/health", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("status").asText()).isEqualTo("UP");
    }

    @Test
    void sendsAndReadsNotificationsAndRecordsSearchableAuditEvents() {
        org.mockito.BDDMockito.given(identityClient.authorize(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()))
                .willAnswer(invocation -> {
                    String authorization = invocation.getArgument(0);
                    String permission = invocation.getArgument(1);
                    long userId = authorization.contains("admin") ? 1L : 2L;
                    java.util.Set<String> roles = authorization.contains("admin")
                            ? java.util.Set.of("SYSTEM_ADMIN") : java.util.Set.of("STUDENT");
                    boolean permitted = permission.equals("support:notification:read") || roles.contains("SYSTEM_ADMIN");
                    return new InternalAuthorizationResponse(userId, authorization, roles,
                            java.util.Set.of(permission), permitted);
                });

        org.springframework.http.HttpHeaders internalHeaders = new org.springframework.http.HttpHeaders();
        internalHeaders.set("X-Platform-Internal-Token", "test-internal-token");
        ResponseEntity<JsonNode> sent = restTemplate.exchange("/api/support/internal/notifications",
                org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(java.util.Map.of(
                        "recipientUserId", 2, "title", "预约提醒", "content", "你有一项预约待处理"), internalHeaders),
                JsonNode.class);
        assertThat(sent.getStatusCode()).isEqualTo(HttpStatus.OK);
        long notificationId = sent.getBody().path("data").path("id").asLong();

        org.springframework.http.HttpHeaders userHeaders = new org.springframework.http.HttpHeaders();
        userHeaders.setBearerAuth("student-session");
        ResponseEntity<JsonNode> inbox = restTemplate.exchange("/api/support/users/2/notifications",
                org.springframework.http.HttpMethod.GET, new org.springframework.http.HttpEntity<>(userHeaders), JsonNode.class);
        assertThat(inbox.getBody().path("data").size()).isEqualTo(1);
        ResponseEntity<JsonNode> read = restTemplate.exchange(
                "/api/support/users/2/notifications/" + notificationId + "/read",
                org.springframework.http.HttpMethod.POST, new org.springframework.http.HttpEntity<>(userHeaders), JsonNode.class);
        assertThat(read.getBody().path("data").path("status").asText()).isEqualTo("READ");

        ResponseEntity<JsonNode> crossUser = restTemplate.exchange("/api/support/users/1/notifications",
                org.springframework.http.HttpMethod.GET, new org.springframework.http.HttpEntity<>(userHeaders), JsonNode.class);
        assertThat(crossUser.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(crossUser.getBody().path("code").asInt()).isEqualTo(6112);
        assertThat(crossUser.getBody().path("code").asInt()).isEqualTo(6112);

        restTemplate.exchange("/api/support/internal/audit-events", org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(java.util.Map.of(
                        "actorUserId", 2, "actorName", "student-1", "moduleCode", "M1",
                        "actionCode", "RESERVATION_CREATED", "targetType", "SEAT",
                        "targetId", "101", "outcome", "SUCCESS",
                        "occurredAt", java.time.LocalDateTime.of(2026, 12, 10, 10, 0).toString()), internalHeaders),
                JsonNode.class);

        org.springframework.http.HttpHeaders adminHeaders = new org.springframework.http.HttpHeaders();
        adminHeaders.setBearerAuth("admin-session");
        ResponseEntity<JsonNode> audits = restTemplate.exchange(
                "/api/support/audit-events?moduleCode=M1&actionCode=RESERVATION_CREATED",
                org.springframework.http.HttpMethod.GET, new org.springframework.http.HttpEntity<>(adminHeaders), JsonNode.class);
        assertThat(audits.getBody().path("data").size()).isEqualTo(1);
        assertThat(audits.getBody().path("data").get(0).path("targetId").asText()).isEqualTo("101");
    }
}
