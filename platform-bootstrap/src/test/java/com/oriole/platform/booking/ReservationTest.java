package com.oriole.platform.booking;

import com.fasterxml.jackson.databind.JsonNode;
import com.oriole.platform.IsolatedDatabaseTest;
import com.oriole.platform.booking.api.ReservationModels.ReserveSeat;
import com.oriole.platform.booking.api.RoomOccupancy.Request;
import com.oriole.platform.booking.api.RoomOccupancy;
import com.oriole.platform.booking.error.SeatError;
import com.oriole.platform.identity.api.IdentityAccess;
import com.oriole.platform.identity.api.IdentityModels.UserView;
import com.oriole.platform.resource.api.ResourceModels.SeatSearchQuery;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import com.oriole.platform.resource.service.ResourceService;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "seat.classroom-token=test-only")
class ReservationTest extends IsolatedDatabaseTest {
    private static final SeatSearchQuery CAMPUS = new SeatSearchQuery(1, null, null, null, null, null);
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @MockBean IdentityAccess identity;
    @MockBean ResourceService catalog;

    private final LocalDateTime start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
    private final LocalDateTime end = start.plusHours(1);

    @BeforeEach
    void configureClient() {
        // 房间竞争用例共用 student90，隔离各用例在同一时段创建的预约。
        db.update("DELETE FROM seat_reservations WHERE user_id=90");
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
    }

    @Test
    void concurrentFirstBookingsCannotOverlapAndOwnerCanRetry() throws Exception {
        var seat = new SeatView(1L, 2L, "A1", "A1", "STANDARD", List.of(), "ACTIVE");
        when(catalog.roomIdOfSeat(1)).thenReturn(Optional.of(2L));
        when(catalog.activeSeats(eq(CAMPUS), eq(1L), any(), eq(0L), eq(1))).thenReturn(List.of(seat));
        when(catalog.activeSeats(eq(CAMPUS), eq(null), any(), eq(0L), eq(51))).thenReturn(List.of(seat));
        for (long id : List.of(1L, 2L)) {
            when(identity.currentUser("Bearer student" + id))
                    .thenReturn(new UserView(id, "student" + id, "", "", "ACTIVE", Set.of(), null));
        }

        String search = "/api/seat/search?campusId=1&startsAt=" + start + "&endsAt=" + end;
        assertThat(http.getForObject(search, JsonNode.class).at("/data/seats/0/id").asLong()).isEqualTo(1);
        var ready = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(competingRequest(1, ready, release, start, end));
            var second = pool.submit(competingRequest(2, ready, release, start.plusMinutes(10), end.plusMinutes(10)));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            release.countDown();
            var responses = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            assertThat(responses.stream().map(r -> r.path("code").asInt()).toList())
                    .containsExactlyInAnyOrder(200, SeatError.OVERLAP.getCode());
            JsonNode winner = responses.stream().filter(r -> r.path("code").asInt() == 200).findFirst().orElseThrow().get("data");
            long owner = winner.path("userId").asLong();
            LocalDateTime winningStart = LocalDateTime.parse(winner.path("startsAt").asText());
            LocalDateTime winningEnd = LocalDateTime.parse(winner.path("endsAt").asText());
            assertThat(book(owner, 1, winningStart, winningEnd).at("/data/id")).isEqualTo(winner.get("id"));
            assertThat(mine(owner).path("data").size()).isEqualTo(1);
            assertThat(mine(3 - owner).path("data").size()).isZero();
            assertThat(http.getForObject(search, JsonNode.class).at("/data/seats").size()).isZero();
            assertThat(book(owner, 1, winningEnd, winningEnd.plusHours(1)).path("code").asInt()).isEqualTo(200);
        }
    }

    @Test
    void rejectsMissingIdentityInvalidIntervalsAndInactiveSeats() {
        var request = new ReserveSeat(1, 8, start, end);
        assertThat(http.postForEntity("/api/seat/reservations", request, JsonNode.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        when(identity.currentUser("Bearer student3")).thenReturn(
                new UserView(3L, "student3", "", "", "ACTIVE", Set.of(), null));
        assertThat(book(3, 8, start, start).path("code").asInt()).isEqualTo(SeatError.INVALID_INTERVAL.getCode());
        assertThat(book(3, 8, start.minusDays(2), end).path("code").asInt()).isEqualTo(SeatError.INVALID_INTERVAL.getCode());
        when(catalog.roomIdOfSeat(8)).thenReturn(Optional.of(2L));
        when(catalog.activeSeats(eq(CAMPUS), eq(8L), any(), eq(0L), eq(1))).thenReturn(List.of());
        assertThat(book(3, 8, start, end).path("code").asInt()).isEqualTo(SeatError.UNAVAILABLE.getCode());
        assertThat(mine(3).path("data").size()).isZero();
    }

    @Test
    void wholeRoomBlocksSearchAndWritesOnlyDuringOverlap() {
        var seat = roomSeat(31);
        var other = roomSeat(32);
        var second = new SeatView(330L, 31L, "B", "B", "STANDARD", List.of(), "ACTIVE");
        when(catalog.listSeats(31)).thenReturn(List.of(seat, second));
        when(catalog.activeSeats(eq(CAMPUS), eq(null), any(), eq(0L), eq(51)))
                .thenReturn(List.of(seat, second, other));
        var request = occupancy(31, start, end);
        JsonNode receipt = occupy(request);
        assertThat(receipt.at("/data/outcome").asText()).isEqualTo("CONFIRMED");
        assertThat(occupy(request)).isEqualTo(receipt);
        assertThat(occupy(new Request(request.applicationId(), 31, start, end.plusHours(1))).path("code").asInt())
                .isEqualTo(SeatError.APPLICATION_MISMATCH.getCode());
        assertThat(occupy(occupancy(31, start.plusMinutes(1), end)).at("/data/outcome").asText()).isEqualTo("CONFLICT");
        String search = "/api/seat/search?campusId=1&startsAt=" + start + "&endsAt=" + end;
        JsonNode seats = http.getForObject(search, JsonNode.class).at("/data/seats");
        assertThat(seats.size()).isOne();
        assertThat(seats.get(0).get("id").asLong()).isEqualTo(other.id());
        assertThat(book(90, seat.id(), start, end).path("code").asInt()).isEqualTo(SeatError.OVERLAP.getCode());
        assertThat(book(90, seat.id(), end, end.plusHours(1)).path("code").asInt()).isEqualTo(200);
        assertThat(occupy(occupancy(31, start.minusHours(1), start)).at("/data/outcome").asText()).isEqualTo("CONFIRMED");
    }

    @Test
    void refusesExistingBookingsAndMaintenanceWithoutLeavingABlock() {
        var seat = roomSeat(41);
        assertThat(book(90, seat.id(), start, end).path("code").asInt()).isEqualTo(200);
        assertThat(occupy(occupancy(41, start.minusMinutes(1), end)).at("/data/outcome").asText()).isEqualTo("CONFLICT");
        roomSeat(42);
        db.update("""
                INSERT INTO seat_room_availability_blocks(room_id, source_type, source_id, version, blocked)
                VALUES (42, 'M3_MAINTENANCE', 'repair42', 1, 1)
                """);
        var blocked = occupancy(42, start, end);
        assertThat(occupy(blocked).at("/data/outcome").asText()).isEqualTo("CONFLICT");
        db.update("UPDATE seat_room_availability_blocks SET blocked=0 WHERE room_id=42");
        assertThat(occupy(blocked).at("/data/outcome").asText()).isEqualTo("CONFLICT");
        assertThat(occupy(occupancy(42, start, end)).at("/data/outcome").asText()).isEqualTo("CONFIRMED");
    }

    @Test
    void closingMaintenanceOnlyReleasesItsOwnRestriction() {
        var seat = roomSeat(81);
        when(catalog.activeSeats(eq(CAMPUS), eq(null), any(), eq(0L), eq(51))).thenReturn(List.of(seat));
        var confirmed = occupancy(81, start, end);
        assertThat(occupy(confirmed).at("/data/outcome").asText()).isEqualTo("CONFIRMED");
        for (String ticket : List.of("repair81a", "repair81b")) {
            db.update("""
                    INSERT INTO seat_room_availability_blocks(room_id, source_type, source_id, version, blocked)
                    VALUES (81, 'M3_MAINTENANCE', ?, 1, 1)
                    """, ticket);
        }
        String adjacent = "/api/seat/search?campusId=1&startsAt=" + end + "&endsAt=" + end.plusHours(1);
        db.update("UPDATE seat_room_availability_blocks SET blocked=0, version=2 WHERE source_id='repair81a'");
        JsonNode blocked = http.getForObject(adjacent, JsonNode.class);
        assertThat(blocked.path("code").asInt()).isEqualTo(200);
        assertThat(blocked.at("/data/seats").isArray() && blocked.at("/data/seats").isEmpty()).isTrue();
        assertThat(book(90, seat.id(), end, end.plusHours(1)).path("code").asInt())
                .isEqualTo(SeatError.OVERLAP.getCode());

        db.update("UPDATE seat_room_availability_blocks SET blocked=0, version=2 WHERE source_id='repair81b'");
        assertThat(http.getForObject(adjacent, JsonNode.class).at("/data/seats/0/id").asLong()).isEqualTo(seat.id());
        assertThat(book(90, seat.id(), end, end.plusHours(1)).path("code").asInt()).isEqualTo(200);
        assertThat(book(90, seat.id(), start, end).path("code").asInt()).isEqualTo(SeatError.OVERLAP.getCode());
        assertThat(occupy(confirmed).at("/data/outcome").asText()).isEqualTo("CONFIRMED");
    }

    @Test
    void failedCatalogCanRetryAndLateFirstDeliveryExpires() {
        var request = occupancy(51, start, end);
        when(catalog.listSeats(51)).thenReturn(null);
        assertThat(http.postForObject(RoomOccupancy.PATH, request, JsonNode.class).path("code").asInt())
                .isEqualTo(SeatError.INTERNAL_TOKEN_INVALID.getCode());
        assertThat(occupy(request).path("code").asInt()).isEqualTo(SeatError.CATALOG_FAILED.getCode());
        roomSeat(51);
        assertThat(occupy(request).at("/data/outcome").asText()).isEqualTo("CONFIRMED");
        var late = occupancy(51, start.minusDays(2), end.minusDays(2));
        assertThat(occupy(late).at("/data/outcome").asText()).isEqualTo("EXPIRED");
    }

    @Test
    void releaseIsScopedAndWinsAgainstLateOccupancyRequests() {
        var seat = roomSeat(91);
        var original = occupancy(91, start, end);
        assertThat(occupy(original).at("/data/outcome").asText()).isEqualTo("CONFIRMED");
        var headers = new HttpHeaders();
        headers.set(RoomOccupancy.TOKEN_HEADER, "test-only");
        String path = RoomOccupancy.PATH + "/release";
        var wrong = new Request(original.applicationId(), 91, start, end.plusHours(1));
        assertThat(http.postForObject(path, new HttpEntity<>(wrong, headers), JsonNode.class).path("code").asInt())
                .isEqualTo(SeatError.APPLICATION_MISMATCH.getCode());
        var late = occupancy(91, start, end);
        assertThat(http.postForObject(path, new HttpEntity<>(late, headers), JsonNode.class)
                .at("/data/outcome").asText()).isEqualTo("RELEASED");
        assertThat(occupy(late).at("/data/outcome").asText()).isEqualTo("RELEASED");
        assertThat(book(90, seat.id(), start, end).path("code").asInt()).isEqualTo(SeatError.OVERLAP.getCode());
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThat(http.postForObject(path, new HttpEntity<>(original, headers), JsonNode.class)
                    .at("/data/outcome").asText()).isEqualTo("RELEASED");
        }
        assertThat(occupy(original).at("/data/outcome").asText()).isEqualTo("RELEASED");
        assertThat(book(90, seat.id(), start, end).path("code").asInt()).isEqualTo(200);
    }

    @Test
    void concurrentRedeliveryReturnsOneDurableReceipt() throws Exception {
        roomSeat(71);
        var request = occupancy(71, start, end);
        var release = new CountDownLatch(1);
        Callable<JsonNode> send = () -> {
            release.await();
            return occupy(request);
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(send);
            var second = pool.submit(send);
            release.countDown();
            var receipt = first.get(10, TimeUnit.SECONDS);
            assertThat(receipt.at("/data/outcome").asText()).isEqualTo("CONFIRMED");
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(receipt);
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM seat_classroom_occupancies WHERE application_id=?",
                Integer.class, request.applicationId())).isOne();
    }

    @Test
    void simultaneousIndividualAndWholeRoomBookingsHaveOneWinner() throws Exception {
        var seat = roomSeat(61);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var individual = pool.submit(() -> {
                release.await();
                return book(90, seat.id(), start, end).path("code").asInt();
            });
            var room = pool.submit(() -> {
                release.await();
                return occupy(occupancy(61, start, end)).at("/data/outcome").asText();
            });
            release.countDown();
            int code = individual.get(10, TimeUnit.SECONDS);
            assertThat(code).isIn(200, SeatError.OVERLAP.getCode());
            assertThat(room.get(10, TimeUnit.SECONDS)).isEqualTo(code == 200 ? "CONFLICT" : "CONFIRMED");
        }
    }

    private SeatView roomSeat(long roomId) {
        var seat = new SeatView(roomId * 10, roomId, "A", "A", "STANDARD", List.of(), "ACTIVE");
        when(catalog.roomIdOfSeat(seat.id())).thenReturn(Optional.of(roomId));
        when(catalog.listSeats(roomId)).thenReturn(List.of(seat));
        when(catalog.lockBookableRoom(roomId, null, null)).thenReturn(true);
        when(catalog.activeSeats(eq(CAMPUS), eq(seat.id()), any(), eq(0L), eq(1))).thenReturn(List.of(seat));
        when(identity.currentUser("Bearer student90"))
                .thenReturn(new UserView(90L, "student90", "", "", "ACTIVE", Set.of(), null));
        return seat;
    }

    private Request occupancy(long roomId, LocalDateTime from, LocalDateTime to) {
        return new Request(UUID.randomUUID().toString(), roomId, from, to);
    }

    private JsonNode occupy(Request request) {
        var headers = new HttpHeaders();
        headers.set(RoomOccupancy.TOKEN_HEADER, "test-only");
        return http.postForObject(RoomOccupancy.PATH, new HttpEntity<>(request, headers), JsonNode.class);
    }

    private Callable<JsonNode> competingRequest(long id, CountDownLatch ready, CountDownLatch release,
            LocalDateTime from, LocalDateTime to) {
        return () -> {
            ready.countDown();
            release.await(5, TimeUnit.SECONDS);
            return book(id, 1, from, to);
        };
    }

    private JsonNode book(long id, long seatId, LocalDateTime from, LocalDateTime to) {
        var headers = new HttpHeaders();
        headers.setBearerAuth("student" + id);
        return http.postForObject("/api/seat/reservations",
                new HttpEntity<>(new ReserveSeat(1, seatId, from, to), headers), JsonNode.class);
    }

    private JsonNode mine(long id) {
        var headers = new HttpHeaders();
        headers.setBearerAuth("student" + id);
        return http.exchange("/api/seat/reservations/mine", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class).getBody();
    }
}
