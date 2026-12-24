package com.oriole.platform.classroom;

import com.fasterxml.jackson.databind.JsonNode;
import com.oriole.platform.classroom.api.ClassroomModels.*;
import com.oriole.platform.classroom.service.ClassroomBookingService;
import com.oriole.platform.common.api.R;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.resource.api.ResourceCatalogClient;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ClassroomApprovalTest {
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired ClassroomBookingService service;
    @MockBean IdentityAuthorizationClient identity;
    @MockBean ResourceCatalogClient catalog;
    static final String PATH = "/api/classroom/applications";

    @BeforeEach
    void configureHttpClient() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
    }

    @Test
    void cannotSubmitWithoutPermissionOrAgainstInactiveRoom() {
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
        var request = new Apply(2, 3, "课堂活动", start, start.plusHours(1));
        assertThat(post(30, "", request).path("code").asInt()).isEqualTo(1231);
        grant(30, "classroom:apply");
        when(catalog.listRooms(2)).thenReturn(R.ok(List.of(new RoomView(3L, 2L, "A", "A", "CLASSROOM", "INACTIVE"))));
        assertThat(post(30, "", request).path("code").asInt()).isEqualTo(8112);
        assertThat(post(30, "", new Apply(2, 3, "课堂活动", start, start)).path("code").asInt()).isEqualTo(8111);
    }

    void grant(long user, String permission) {
        when(identity.authorize("Bearer user" + user, permission)).thenReturn(
                new InternalAuthorizationResponse(user, "user" + user, Set.of(), Set.of(permission), true));
    }

    JsonNode post(long user, String suffix, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("user" + user);
        return http.postForObject(PATH + suffix, new HttpEntity<>(body, headers), JsonNode.class);
    }

    String submit(long user) {
        grant(user, "classroom:apply");
        when(catalog.listRooms(2)).thenReturn(R.ok(List.of(new RoomView(3L, 2L, "A", "A", "CLASSROOM", "ACTIVE"))));
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
        JsonNode response = post(user, "", new Apply(2, 3, "小组讨论", start, start.plusHours(1)));
        assertThat(response.at("/data/status").asText()).isEqualTo("FIRST_REVIEW");
        return "/" + response.at("/data/id").asText();
    }

    @Test
    void onlyTwoDistinctAuthorizedReviewersCanAdvanceToSeatConfirmation() {
        String id = submit(1);
        var approval = new Review(Decision.APPROVE, "同意");
        grant(1, "classroom:review:first");
        grant(2, "classroom:review:first");
        grant(2, "classroom:review:final");
        grant(3, "classroom:review:final");
        assertThat(post(1, id + "/first-review", approval).path("code").asInt()).isEqualTo(8113);
        assertThat(post(3, id + "/final-review", approval).path("code").asInt()).isEqualTo(8113);
        assertThat(post(2, id + "/first-review", approval).path("data").asText()).isEqualTo("FINAL_REVIEW");
        for (long reviewer : List.of(2L, 3L)) {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth("user" + reviewer);
            JsonNode queue = http.exchange(PATH + "/final-review", HttpMethod.GET, new HttpEntity<>(headers),
                    JsonNode.class).getBody().path("data");
            boolean found = false;
            for (var item : queue) found |= id.equals("/" + item.path("id").asText());
            assertThat(found).isEqualTo(reviewer == 3);
        }
        assertThat(post(2, id + "/final-review", approval).path("code").asInt()).isEqualTo(8113);
        assertThat(post(3, id + "/final-review", approval).path("data").asText()).isEqualTo("AWAITING_SEAT_CONFIRMATION");
        assertThat(post(3, id + "/final-review", approval).path("code").asInt()).isEqualTo(8113);
    }

    @Test
    void reviewPermissionsAreIndependentForQueuesAndDecisions() {
        String id = submit(71);
        grant(72, "classroom:review:first");
        grant(73, "classroom:review:final");
        var approval = new Review(Decision.APPROVE, "同意");
        assertThat(queueStatus(73, "/first-review")).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post(73, id + "/first-review", approval).path("code").asInt()).isEqualTo(1231);
        assertThat(queueStatus(72, "/first-review")).isEqualTo(HttpStatus.OK);
        assertThat(post(72, id + "/first-review", approval).path("data").asText()).isEqualTo("FINAL_REVIEW");

        assertThat(queueStatus(72, "/final-review")).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post(72, id + "/final-review", approval).path("code").asInt()).isEqualTo(1231);
        assertThat(queueStatus(73, "/final-review")).isEqualTo(HttpStatus.OK);
        var reject = new Review(Decision.REJECT, "驳回");
        assertThat(post(73, id + "/final-review", reject).path("data").asText()).isEqualTo("REJECTED");
        assertThat(service.mine(71, 1, 10).getFirst().status()).isEqualTo(Status.REJECTED);
    }

    private HttpStatusCode queueStatus(long user, String suffix) {
        var headers = new HttpHeaders();
        headers.setBearerAuth("user" + user);
        return http.exchange(PATH + suffix, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class).getStatusCode();
    }

    @Test
    void concurrentFirstReviewsHaveOneWinner() throws Exception {
        String id = submit(40);
        grant(41, "classroom:review:first");
        grant(42, "classroom:review:first");
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var futures = List.of(41L, 42L).stream().map(user -> pool.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new AssertionError("未同时启动审批");
                return post(user, id + "/first-review", new Review(Decision.APPROVE, "同意")).path("code").asInt();
            })).toList();
            try {
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            } finally {
                start.countDown();
            }
            assertThat(List.of(futures.get(0).get(10, TimeUnit.SECONDS), futures.get(1).get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 8113);
        }
    }

    @Test
    void rejectionAndExpiryAreTerminal() {
        String rejected = submit(10);
        grant(11, "classroom:review:first");
        var reject = new Review(Decision.REJECT, "时段不合适");
        assertThat(post(11, rejected + "/first-review", reject).path("data").asText()).isEqualTo("REJECTED");
        assertThat(post(11, rejected + "/first-review", reject).path("code").asInt()).isEqualTo(8113);

        String expired = submit(12);
        db.update("UPDATE classroom_bookings SET starts_at='2020-01-01 10:00:00' WHERE id=?", expired.substring(1));
        assertThat(post(11, expired + "/first-review", reject).path("code").asInt()).isEqualTo(8113);
        service.expirePending();
        service.expirePending();
        assertThat(db.queryForObject("SELECT status FROM classroom_bookings WHERE id=?", String.class,
                expired.substring(1))).isEqualTo("EXPIRED");
    }

    @Test
    void onlyOwnerCanCancelAndRetriesProduceOneEvent() {
        String id = submit(81);
        grant(82, "classroom:apply");
        grant(83, "classroom:review:first");
        assertThat(post(82, id + "/cancel", null).path("code").asInt()).isEqualTo(8115);
        assertThat(post(83, id + "/cancel", null).path("code").asInt()).isEqualTo(1231);
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThat(post(81, id + "/cancel", null).path("data").asText()).isEqualTo("CANCELLED");
        }
        assertThat(post(83, id + "/first-review", new Review(Decision.APPROVE, "同意"))
                .path("code").asInt()).isEqualTo(8113);
        assertThat(db.queryForList("SELECT action_code FROM classroom_events WHERE application_id=? ORDER BY id",
                String.class, id.substring(1))).containsExactly("SUBMITTED", "CANCELLED");
        String second = submit(81);
        post(83, second + "/first-review", new Review(Decision.APPROVE, "同意"));
        assertThat(post(81, second + "/cancel", null).path("data").asText()).isEqualTo("CANCELLED");
    }

    @Test
    void rejectedOrStartedApplicationCannotBeCancelledAndExpiryEmitsOnce() {
        String rejected = submit(91);
        grant(92, "classroom:review:first");
        post(92, rejected + "/first-review", new Review(Decision.REJECT, "驳回"));
        assertThat(post(91, rejected + "/cancel", null).path("code").asInt()).isEqualTo(8115);
        String late = submit(91);
        db.update("UPDATE classroom_bookings SET starts_at='2020-01-01 10:00:00' WHERE id=?", late.substring(1));
        assertThat(post(91, late + "/cancel", null).path("code").asInt()).isEqualTo(8115);
        service.expirePending();
        service.expirePending();
        assertThat(db.queryForList("SELECT action_code FROM classroom_events WHERE application_id=? ORDER BY id",
                String.class, late.substring(1))).containsExactly("SUBMITTED", "APPROVAL_EXPIRED");
    }

    @Test
    void mineIsScopedToAuthenticatedApplicant() {
        String id = submit(20).substring(1);
        grant(21, "classroom:apply");
        for (long user : List.of(20L, 21L)) {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth("user" + user);
            JsonNode rows = http.exchange(PATH + "/mine", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class)
                    .getBody().path("data");
            if (user == 20) assertThat(rows.at("/0/id").asText()).isEqualTo(id);
            else assertThat(rows.isArray() && rows.isEmpty()).isTrue();
        }
    }
}
