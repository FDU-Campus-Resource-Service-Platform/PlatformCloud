package com.oriole.platform;

import com.oriole.platform.booking.api.MaintenanceRestriction;
import com.oriole.platform.booking.api.MaintenanceRestriction.Change;
import com.oriole.platform.booking.api.RoomOccupancy;
import com.oriole.platform.booking.service.AttendanceTask;
import com.oriole.platform.booking.service.BookingRules;
import com.oriole.platform.common.core.exception.ServiceException;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class SeatWorkflowTest extends PlatformApiTest {
    static final String BASE = "/api/seat/reservations";
    @Autowired JdbcTemplate db;
    @Autowired AttendanceTask task;
    @Autowired MaintenanceRestriction maintenance;
    @Autowired RoomOccupancy rooms;

    private Map<String, Object> slot(Space space, LocalDateTime start) {
        return Map.of("campusId", space.campus(), "seatId", space.seat(),
                "startsAt", start, "endsAt", start.plusHours(1));
    }

    @Test
    void reminderAndCheckInAreIdempotentAndPrivate() {
        var admin = bootstrap();
        var student = account(admin, "attendee", "support:notification:read");
        var space = space(admin);
        var start = BookingRules.now().plusMinutes(5);
        var booking = post(student, BASE, slot(space, start));
        String id = booking.get("id").asText();
        assertThat(booking.get("status").asText()).isEqualTo("BOOKED");
        assertThat(get(student, BASE + "/mine").at("/0/location/seatCode").asText()).isEqualTo("01");
        assertThat(request(admin, HttpMethod.POST, BASE + "/" + id + "/check-in", null)
                .getBody().path("code").asInt()).isEqualTo(7120);
        task.scan();
        task.scan();
        var checked = post(student, BASE + "/" + id + "/check-in", null);
        assertThat(checked.path("status").asText()).isEqualTo("CHECKED_IN");
        assertThat(post(student, BASE + "/" + id + "/check-in", null)).isEqualTo(checked);
        assertThat(request(student, HttpMethod.POST, BASE + "/" + id + "/cancel", null)
                .getBody().path("code").asInt()).isEqualTo(7122);
        db.update("UPDATE seat_reservations SET deadline=? WHERE id=?", BookingRules.now().minusMinutes(1), id);
        task.scan();
        assertThat(get(student, SUPPORT + "/users/" + student.id() + "/notifications")).hasSize(1);
        assertThat(get(admin, SUPPORT + "/audit-events?moduleCode=M1&targetId=" + id)).hasSize(3);
        assertThat(get(admin, "/api/seat/statistics?date=" + start.toLocalDate()).path("attended").asInt()).isOne();
        assertThat(request(student, HttpMethod.GET, "/api/seat/statistics?date=" + start.toLocalDate(), null)
                .getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void missedCheckInReleasesSeatAndKeepsOneViolation() {
        var admin = bootstrap();
        var space = space(admin);
        var start = BookingRules.now().plusMinutes(5);
        var original = slot(space, start);
        var id = post(admin, BASE, original).get("id").asText();
        db.update("UPDATE seat_reservations SET starts_at=?, deadline=? WHERE id=?",
                start.minusMinutes(25), start.minusMinutes(10), id);
        assertThat(request(admin, HttpMethod.POST, BASE + "/" + id + "/check-in", null)
                .getBody().path("code").asInt()).isEqualTo(7121);
        task.scan();
        task.scan();
        assertThat(get(admin, BASE + "/mine?violationsOnly=true")).hasSize(1);
        assertThat(get(admin, BASE + "/mine").at("/0/status").asText()).isEqualTo("NO_SHOW");
        assertThat(get(admin, SUPPORT + "/users/" + admin.id() + "/notifications")).hasSize(1);
        String query = "?campusId=" + space.campus() + "&startsAt=" + start + "&endsAt=" + start.plusHours(1);
        assertThat(get(admin, "/api/seat/search" + query).path("seats")).hasSize(1);
        assertThat(post(admin, BASE, original).path("id").asText()).isNotEqualTo(id);
    }

    @Test
    void cancellationAndMaintenanceRespectIndependentSources() {
        var admin = bootstrap();
        var space = space(admin);
        var start = BookingRules.now().plusHours(1);
        String sources = "/api/seat/sources?seatId=" + space.seat() + "&startsAt=" + start + "&endsAt=" + start.plusHours(1);
        var id = post(admin, BASE, slot(space, start)).get("id").asText();
        assertThat(get(admin, sources).at("/0/sourceId").asText()).isEqualTo(id);
        assertThat(request(admin, HttpMethod.POST, BASE + "/" + id + "/check-in", null)
                .getBody().path("code").asInt()).isEqualTo(7121);
        assertThat(post(admin, BASE + "/" + id + "/cancel", null).path("status").asText()).isEqualTo("CANCELLED");
        post(admin, BASE + "/" + id + "/cancel", null);
        var room = new RoomOccupancy.Request(UUID.randomUUID().toString(), space.room(), start, start.plusHours(1));
        assertThat(rooms.occupy(room).outcome()).isEqualTo(RoomOccupancy.Outcome.CONFIRMED);
        maintenance.apply(new Change(space.room(), 10, 1, true));
        maintenance.apply(new Change(space.room(), 11, 1, true));
        assertThat(get(admin, sources)).hasSize(3);
        rooms.release(room);
        maintenance.apply(new Change(space.room(), 10, 2, false));
        maintenance.apply(new Change(space.room(), 10, 1, true));
        assertThat(get(admin, sources)).hasSize(1);
        assertThat(get(admin, sources).at("/0/sourceId").asText()).isEqualTo("11");
        assertThat(request(admin, HttpMethod.POST, BASE, slot(space, start)).getBody().path("code").asInt()).isEqualTo(7113);
        maintenance.apply(new Change(space.room(), 11, 2, false));
        var second = post(admin, BASE, slot(space, start));
        maintenance.apply(new Change(space.room(), 12, 1, true));
        db.update("UPDATE seat_reservations SET starts_at=?, deadline=? WHERE id=?",
                BookingRules.now().minusMinutes(30), BookingRules.now().minusMinutes(15), second.get("id").asText());
        task.scan();
        assertThat(get(admin, BASE + "/mine?violationsOnly=true")).isEmpty();
        assertThat(get(admin, BASE + "/mine").at("/1/status").asText()).isEqualTo("EXCUSED");
    }

    @Test
    void existingBookingsStayOccupiedWithoutAttendanceObligations() {
        var admin = bootstrap();
        var space = space(admin);
        var start = BookingRules.now().plusMinutes(5);
        String id = UUID.randomUUID().toString();
        db.update("INSERT INTO seat_reservations (id, user_id, seat_id, starts_at, ends_at) VALUES (?,?,?,?,?)",
                id, admin.id(), space.seat(), start, start.plusHours(1));
        task.scan();
        assertThat(get(admin, BASE + "/mine").at("/0/status").asText()).isEqualTo("LEGACY");
        assertThat(get(admin, BASE + "/mine?violationsOnly=true")).isEmpty();
        assertThat(get(admin, SUPPORT + "/users/" + admin.id() + "/notifications")).isEmpty();
        var room = new RoomOccupancy.Request(UUID.randomUUID().toString(), space.room(), start, start.plusHours(1));
        assertThat(rooms.occupy(room).outcome()).isEqualTo(RoomOccupancy.Outcome.CONFLICT);
        post(admin, BASE + "/" + id + "/cancel", null);
        assertThat(post(admin, BASE, slot(space, start)).path("status").asText()).isEqualTo("BOOKED");
    }

    @Test
    void userCannotRaceTwoDifferentRooms() throws Exception {
        var admin = bootstrap();
        var first = space(admin);
        long room = post(admin, RESOURCES + "/floors/" + first.floor() + "/rooms",
                Map.of("code", "102", "name", "二室", "roomType", "STUDY_ROOM")).path("id").asLong();
        long seat = post(admin, RESOURCES + "/rooms/" + room + "/seats",
                Map.of("code", "02", "name", "B", "seatType", "STANDARD")).path("id").asLong();
        var second = new Space(first.campus(), first.building(), first.floor(), room, seat);
        var start = BookingRules.now().plusDays(1);
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var calls = java.util.stream.Stream.of(first, second).map(space -> pool.submit(() -> {
                gate.await();
                return request(admin, HttpMethod.POST, BASE, slot(space, start)).getBody().path("code").asInt();
            })).toList();
            gate.countDown();
            assertThat(java.util.List.of(calls.get(0).get(10, TimeUnit.SECONDS), calls.get(1).get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 7123);
        }
    }

    @Test
    void openingAndDurationLimitsHaveInclusiveBoundaries() {
        var rules = new BookingRules(8, 22, 7, 120, 15, 15, 15);
        var tomorrow = BookingRules.now().toLocalDate().plusDays(1).atStartOfDay();
        rules.validateInterval(tomorrow.plusHours(20), tomorrow.plusHours(22));
        for (var start : java.util.List.of(tomorrow, tomorrow.plusHours(21), tomorrow.plusDays(7).plusHours(8))) {
            assertThatThrownBy(() -> rules.validateInterval(start, start.plusHours(2))).isInstanceOf(ServiceException.class);
        }
        assertThatThrownBy(() -> rules.validateInterval(tomorrow.plusHours(9), tomorrow.plusHours(12)))
                .isInstanceOf(ServiceException.class);
    }
}
