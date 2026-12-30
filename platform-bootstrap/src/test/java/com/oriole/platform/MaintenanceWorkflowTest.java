package com.oriole.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.oriole.platform.maintenance.service.MaintenanceService;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class MaintenanceWorkflowTest extends PlatformApiTest {
    private static final String TICKETS = "/api/maintenance/tickets";
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Autowired MaintenanceService service;
    @Autowired JdbcTemplate db;
    @Autowired Flyway flyway;
    private Session admin;
    private Session reporter;
    private Session dispatcher;
    private Session technician;
    private Space space;

    @BeforeEach
    void setup() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        admin = bootstrap();
        reporter = account(admin, "resident", "maintenance:report", "maintenance:accept", "support:notification:read");
        dispatcher = account(admin, "dispatcher", "maintenance:dispatch");
        technician = account(admin, "operator", "maintenance:operate", "support:notification:read");
        space = space(admin);
    }

    @Test
    void wholeRoomStaysBlockedThroughReworkAndOnlyTheReporterCanAcceptAndRateOnce() {
        post(admin, RESOURCES + "/rooms/" + space.room() + "/seats",
                Map.of("code", "02", "name", "第二座位", "seatType", "NORMAL", "features", new String[]{}));
        var start = LocalDateTime.now(ZONE).plusDays(1).withNano(0);
        var end = start.plusHours(1);
        String search = "/api/seat/search?campusId=" + space.campus() + "&startsAt=" + start + "&endsAt=" + end;
        var booking = Map.of("campusId", space.campus(), "seatId", space.seat(), "startsAt", start, "endsAt", end);
        var ticket = report("URGENT");
        long id = ticket.get("id").asLong();
        String path = TICKETS + "/" + id;
        assertThat(ticket.get("status").asText()).isEqualTo("REPORTED");
        assertThat(hoursUntilDeadline(ticket)).isEqualTo(4);
        assertThat(get(reporter, TICKETS + "/mine").at("/0/id").asLong()).isEqualTo(id);
        post(dispatcher, path + "/assignment", Map.of("technicianUserId", technician.id()));
        assertThat(get(technician, TICKETS + "/assigned").at("/0/id").asLong()).isEqualTo(id);
        assertThat(get(null, search).get("seats")).hasSize(2);
        assertThat(post(technician, path + "/start", null).get("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(get(null, search).get("seats")).isEmpty();
        assertThat(code(reporter, HttpMethod.POST, "/api/seat/reservations", booking)).isEqualTo(7113);
        assertThat(code(technician, HttpMethod.POST, path + "/start", null)).isEqualTo(7621);
        assertThat(code(reporter, HttpMethod.POST, path + "/evaluation", Map.of("rating", 4))).isEqualTo(7621);

        expire(id);
        assertThat(service.escalateExpired()).isOne();
        assertThat(service.escalateExpired()).isZero();
        assertThat(get(reporter, path).get("escalated").asBoolean()).isTrue();
        post(technician, path + "/completion", Map.of("repairNote", "更换电源"));
        assertThat(get(null, search).get("seats")).isEmpty();
        assertThat(code(admin, HttpMethod.POST, path + "/acceptance", Map.of("accepted", true))).isEqualTo(7631);
        var returned = post(reporter, path + "/acceptance", Map.of("accepted", false, "comment", "仍有异响"));
        assertThat(returned.path("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(get(reporter, path).get("escalated").asBoolean()).isFalse();
        assertThat(service.escalateExpired()).isZero();
        assertThat(get(null, search).get("seats")).isEmpty();
        expire(id);
        assertThat(service.escalateExpired()).isOne();
        assertThat(service.escalateExpired()).isZero();
        assertThat(get(technician, path).path("escalationLevel").asInt()).isEqualTo(2);
        post(technician, path + "/completion", Map.of());
        var accepted = post(reporter, path + "/acceptance", Map.of("accepted", true));
        assertThat(accepted.get("status").asText()).isEqualTo("CLOSED");
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM maintenance_tickets
                WHERE id = ? AND repair_note IS NULL AND acceptance_comment IS NULL
                """, Integer.class, id)).isOne();
        assertThat(get(technician, TICKETS + "/assigned")).isEmpty();
        assertThat(get(null, search).get("seats")).hasSize(2);
        assertThat(post(reporter, "/api/seat/reservations", booking).get("userId").asLong()).isEqualTo(reporter.id());
        assertThat(request(reporter, HttpMethod.POST, path + "/evaluation", Map.of("rating", 6))
                .getStatusCode().value()).isEqualTo(400);
        assertThat(code(admin, HttpMethod.POST, path + "/evaluation", Map.of("rating", 5))).isEqualTo(7631);
        assertThat(post(reporter, path + "/evaluation", Map.of("rating", 5, "comment", "已修好"))
                .get("rating").asInt()).isEqualTo(5);
        assertThat(code(reporter, HttpMethod.POST, path + "/evaluation", Map.of("rating", 1))).isEqualTo(7651);

        var history = get(reporter, path + "/events");
        assertThat(history).extracting(row -> row.path("action").asText()).containsExactly(
                "REPORTED", "ASSIGNED", "STARTED", "ESCALATED", "COMPLETED", "REJECTED",
                "ESCALATED", "COMPLETED", "ACCEPTED", "EVALUATED");
        assertThat(history.at("/4/comment").asText()).isEqualTo("更换电源");
        assertThat(history.at("/5/comment").asText()).isEqualTo("仍有异响");
        var audit = get(admin, SUPPORT + "/audit-events?moduleCode=M3&targetId=" + id);
        assertThat(audit).hasSize(history.size());
        assertThat(audit.toString()).doesNotContain("更换电源", "仍有异响", "插座损坏", "已修好", reporter.token());
        assertThat(get(reporter, SUPPORT + "/users/" + reporter.id() + "/notifications")).hasSize(4);
        assertThat(get(technician, SUPPORT + "/users/" + technician.id() + "/notifications")).hasSize(5);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(get(reporter, path).get("rating").asInt()).isEqualTo(5);
    }

    @Test
    void dispatchRequiresRealGrantsAndRejectsStaleChangesWithoutExposingPrivateDetails() {
        var other = account(admin, "other", "maintenance:operate");
        var access = get(reporter, TICKETS + "/access");
        assertThat(access.get("report").asBoolean()).isTrue();
        assertThat(access.get("accept").asBoolean()).isTrue();
        assertThat(access.get("dispatch").asBoolean()).isFalse();
        assertThat(access.get("operate").asBoolean()).isFalse();
        assertThat(request(reporter, HttpMethod.GET, TICKETS + "/dispatch", null)
                .getStatusCode().value()).isEqualTo(403);
        assertThat(code(reporter, HttpMethod.GET, TICKETS + "/mine?size=101", null)).isEqualTo(7671);
        assertThat(code(reporter, HttpMethod.POST, TICKETS, Map.of("roomId", space.room(), "seatId", space.seat() + 1,
                "title", "错误座位", "description", "位置不匹配", "urgency", "NORMAL"))).isEqualTo(7661);
        var ticket = report("NORMAL");
        assertThat(hoursUntilDeadline(ticket)).isEqualTo(24);
        String path = TICKETS + "/" + ticket.get("id").asLong();
        var queue = get(dispatcher, TICKETS + "/dispatch");
        assertThat(queue).hasSize(1);
        assertThat(queue.get(0).has("reporterUserId")).isFalse();
        assertThat(request(dispatcher, HttpMethod.GET, path + "/events", null).getStatusCode().value()).isEqualTo(403);
        assertThat(code(other, HttpMethod.GET, path, null)).isEqualTo(7631);
        String assign = path + "/assignment";
        assertThat(code(dispatcher, HttpMethod.POST, assign, Map.of("technicianUserId", admin.id()))).isEqualTo(7642);
        var initial = Map.of("technicianUserId", technician.id());
        assertThat(post(dispatcher, assign, initial).has("reporterUserId")).isFalse();
        assertThat(get(dispatcher, TICKETS + "/dispatch")).isEmpty();
        assertThat(get(dispatcher, TICKETS + "/dispatch?assigned=true")).hasSize(1);
        assertThat(code(dispatcher, HttpMethod.POST, assign, initial)).isEqualTo(7621);
        var reassign = Map.of("technicianUserId", other.id(), "previousTechnicianUserId", technician.id());
        post(dispatcher, assign, reassign);
        assertThat(code(dispatcher, HttpMethod.POST, assign, reassign)).isEqualTo(7621);
        assertThat(code(technician, HttpMethod.GET, path + "/events", null)).isEqualTo(7631);
        assertThat(code(technician, HttpMethod.POST, path + "/start", null)).isEqualTo(7641);
        ok(admin, HttpMethod.PATCH, IDENTITY + "/users/" + technician.id(),
                Map.of("displayName", "operator", "status", "DISABLED"));
        assertThat(code(dispatcher, HttpMethod.POST, assign,
                Map.of("technicianUserId", technician.id(), "previousTechnicianUserId", other.id()))).isEqualTo(7642);
        assertThat(get(other, path).get("assignedTechnicianUserId").asLong()).isEqualTo(other.id());
        assertThat(get(other, path + "/events")).hasSize(3);
        post(other, path + "/start", null);
        assertThat(get(dispatcher, TICKETS + "/dispatch?assigned=true")).isEmpty();
    }

    @Test
    void auditFailureRollsBackStartEventOutboxAndBookingTogether() {
        long id = report("NORMAL").get("id").asLong();
        String path = TICKETS + "/" + id;
        post(dispatcher, path + "/assignment", Map.of("technicianUserId", technician.id()));
        db.execute("ALTER TABLE support_audit_events ADD CONSTRAINT reject_start CHECK (action_code <> 'START')");
        try {
            assertThatThrownBy(() -> service.start(id, technician.id()))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        } finally {
            db.execute("ALTER TABLE support_audit_events DROP CONSTRAINT reject_start");
        }
        assertThat(get(technician, path).get("status").asText()).isEqualTo("ASSIGNED");
        assertThat(get(technician, path + "/events")).hasSize(2);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM maintenance_room_block_outbox", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM seat_room_availability_blocks", Integer.class)).isZero();
        post(technician, path + "/start", null);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM seat_room_availability_blocks WHERE blocked = 1",
                Integer.class)).isOne();
    }

    private JsonNode report(String urgency) {
        return post(reporter, TICKETS, Map.of("roomId", space.room(), "seatId", space.seat(),
                "title", "插座损坏", "description", "插座无法供电", "urgency", urgency));
    }

    private long hoursUntilDeadline(JsonNode ticket) {
        return Duration.between(LocalDateTime.parse(ticket.get("createdAt").asText()),
                LocalDateTime.parse(ticket.get("deadlineAt").asText())).toHours();
    }

    private int code(Session actor, HttpMethod method, String path, Object body) {
        return request(actor, method, path, body).getBody().get("code").asInt();
    }

    private void expire(long id) {
        db.update("UPDATE maintenance_tickets SET deadline_at = ? WHERE id = ?", LocalDateTime.now(ZONE).minusHours(1), id);
    }
}
