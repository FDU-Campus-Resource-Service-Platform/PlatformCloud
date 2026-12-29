package com.oriole.platform;

import com.oriole.platform.classroom.service.ClassroomEventDelivery;
import com.oriole.platform.classroom.service.SeatDeliveryService;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import static org.assertj.core.api.Assertions.assertThat;

class ClassroomWorkflowTest extends PlatformApiTest {
    private static final String APPLICATIONS = "/api/classroom/applications";

    @Autowired SeatDeliveryService seatDelivery;
    @Autowired ClassroomEventDelivery events;
    @Autowired Flyway flyway;

    @Test
    void approvalOccupiesTheRoomAndCancellationRestoresSeatsWithOrderedEvents() {
        var admin = bootstrap();
        var applicant = account(admin, "student", "classroom:apply", "support:notification:read");
        var first = account(admin, "first", "classroom:review:first");
        var last = account(admin, "last", "classroom:review:final");
        var space = space(admin);
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
        var end = start.plusHours(2);
        String search = "/api/seat/search?campusId=" + space.campus() + "&startsAt=" + start + "&endsAt=" + end;
        assertThat(get(null, search).at("/seats/0/id").asLong()).isEqualTo(space.seat());

        var application = post(applicant, APPLICATIONS, Map.of("roomId", space.room(), "floorId", space.floor(),
                "purpose", "组会", "startsAt", start, "endsAt", end));
        String id = application.get("id").asText();
        String path = APPLICATIONS + "/" + id;
        var approval = Map.of("decision", "APPROVE", "comment", "同意");
        assertThat(request(applicant, HttpMethod.POST, path + "/first-review", approval)
                .getStatusCode().value()).isEqualTo(403);
        assertThat(post(first, path + "/first-review", approval).asText()).isEqualTo("FINAL_REVIEW");
        assertThat(post(last, path + "/final-review", approval).asText()).isEqualTo("AWAITING_SEAT_CONFIRMATION");
        seatDelivery.dispatch();
        assertThat(get(applicant, APPLICATIONS + "/mine").at("/0/status").asText()).isEqualTo("CONFIRMED");
        assertThat(get(null, search).get("seats")).isEmpty();
        var booking = Map.of("campusId", space.campus(), "seatId", space.seat(), "startsAt", start, "endsAt", end);
        assertThat(request(applicant, HttpMethod.POST, "/api/seat/reservations", booking)
                .getBody().get("code").asInt()).isEqualTo(7113);

        assertThat(post(applicant, path + "/cancel", null).asText()).isEqualTo("CANCELLING");
        seatDelivery.dispatch();
        assertThat(get(applicant, APPLICATIONS + "/mine").at("/0/status").asText()).isEqualTo("CANCELLED");
        assertThat(get(null, search).at("/seats/0/id").asLong()).isEqualTo(space.seat());
        assertThat(post(applicant, "/api/seat/reservations", booking).get("userId").asLong()).isEqualTo(applicant.id());

        // 一次只投递该申请最早的未确认事件，额外扫描一次验证不会重复入库。
        for (int i = 0; i < 7; i++) {
            events.dispatch();
        }
        var inbox = get(applicant, SUPPORT + "/users/" + applicant.id() + "/notifications");
        assertThat(inbox).hasSize(6);
        assertThat(inbox.get(0).get("content").asText()).contains(id, "已撤销");
        var audit = get(admin, SUPPORT + "/audit-events?moduleCode=M2&targetId=" + id);
        assertThat(audit).extracting(item -> item.at("/detail/status").asText())
                .containsExactly("CANCELLED", "CANCELLING", "CONFIRMED", "AWAITING_SEAT_CONFIRMATION",
                        "FINAL_REVIEW", "FIRST_REVIEW");
        assertThat(audit.toString()).doesNotContain("组会", "同意", applicant.token());

        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(get(applicant, APPLICATIONS + "/mine").at("/0/id").asText()).isEqualTo(id);
    }
}
