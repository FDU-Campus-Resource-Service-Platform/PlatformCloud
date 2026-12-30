package com.oriole.platform;

import com.oriole.platform.booking.api.ReservationModels.ReserveSeat;
import com.oriole.platform.booking.api.RoomOccupancy;
import com.oriole.platform.booking.service.ReservationService;
import com.oriole.platform.booking.service.RoomOccupancyService;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceModels.SeatRequest;
import com.oriole.platform.resource.api.ResourceModels.StatusRequest;
import com.oriole.platform.resource.service.ResourceService;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class RoomCatalogRaceTest extends PlatformApiTest {

    @Autowired TransactionTemplate transaction;
    @Autowired JdbcTemplate db;
    @Autowired RoomOccupancyService occupancy;
    @Autowired ReservationService reservations;
    @Autowired ResourceService catalog;

    @Test
    void missingRoomUsesTheOccupancyErrorCode() {
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
        var request = new RoomOccupancy.Request(UUID.randomUUID().toString(), 999, start, start.plusHours(1));
        assertThatThrownBy(() -> occupancy.occupy(request)).isInstanceOfSatisfying(ServiceException.class,
                e -> assertThat(e.getErrorResult().getCode()).isEqualTo(7114));
    }

    @Test
    void missingFloorKeepsTheClassroomApiErrorCode() {
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
        var result = request(bootstrap(), HttpMethod.POST, "/api/classroom/applications",
                Map.of("floorId", 999, "roomId", 888, "purpose", "小组讨论", "startsAt", start, "endsAt", start.plusHours(1)));
        assertThat(result.getBody().path("code").asInt()).isEqualTo(8114);
    }

    @Test
    void aSeatDisabledWhileWaitingForTheRoomIsNoLongerEligible() {
        var admin = bootstrap();
        var space = space(admin);
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(3).withNano(0);
        var request = new ReserveSeat(space.campus(), space.seat(), start, start.plusHours(1));
        db.update("INSERT INTO seat_room_availability_locks(room_id) VALUES (?)", space.room());
        try (var pool = Executors.newSingleThreadExecutor()) {
            var result = transaction.execute(status -> {
                occupancy.lockRoom(space.room());
                var waiting = pool.submit(() -> reservations.reserve(admin.id(), request));
                waitForBlockedTransaction();
                catalog.updateSeatStatus(admin.id(), space.seat(), new StatusRequest("INACTIVE"));
                return waiting;
            });
            assertThatThrownBy(() -> result.get(5, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                    .cause().isInstanceOfSatisfying(ServiceException.class,
                            e -> assertThat(e.getErrorResult().getCode()).isEqualTo(7112));
        }
    }

    @Test
    void roomClosureAlreadyInProgressWinsAgainstNewOccupancy() throws Exception {
        var admin = bootstrap();
        var space = space(admin);
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
        var request = new RoomOccupancy.Request(UUID.randomUUID().toString(), space.room(), start, start.plusHours(1));
        try (var pool = Executors.newSingleThreadExecutor()) {
            var result = transaction.execute(status -> {
                catalog.updateRoomStatus(admin.id(), space.room(), new StatusRequest("INACTIVE"));
                var waiting = pool.submit(() -> occupancy.occupy(request, admin.id()));
                waitForBlockedTransaction();
                return waiting;
            });
            assertThat(result.get(5, TimeUnit.SECONDS).outcome()).isEqualTo(RoomOccupancy.Outcome.CONFLICT);
        }
    }

    @Test
    void membershipRemovalAlreadyInProgressWinsAgainstNewOccupancy() throws Exception {
        var admin = bootstrap();
        var space = space(admin);
        var organization = post(admin, IDENTITY + "/organizations", Map.of("code", "CS", "name", "计算机系"));
        long orgId = organization.get("id").asLong();
        post(admin, IDENTITY + "/users/" + admin.id() + "/organizations/" + orgId, null);
        catalog.setRoomOrganization(admin.id(), space.room(), orgId);
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(1).withNano(0);
        var request = new RoomOccupancy.Request(UUID.randomUUID().toString(), space.room(), start, start.plusHours(1));
        try (var pool = Executors.newSingleThreadExecutor()) {
            var result = transaction.execute(status -> {
                db.update("DELETE FROM identity_user_organizations WHERE user_id=? AND organization_id=?", admin.id(), orgId);
                var waiting = pool.submit(() -> occupancy.occupy(request, admin.id()));
                waitForBlockedTransaction();
                return waiting;
            });
            assertThat(result.get(5, TimeUnit.SECONDS).outcome()).isEqualTo(RoomOccupancy.Outcome.CONFLICT);
        }
    }

    @Test
    void waitingRoomRequestSeesANewSeatBookedBeforeTheLockIsReleased() throws Exception {
        var admin = bootstrap();
        var space = space(admin);
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(3).withNano(0);
        var end = start.plusHours(1);
        var application = new RoomOccupancy.Request(UUID.randomUUID().toString(), space.room(), start, end);
        db.update("INSERT INTO seat_room_availability_locks(room_id) VALUES (?)", space.room());
        try (var pool = Executors.newSingleThreadExecutor()) {
            var result = transaction.execute(status -> {
                occupancy.lockRoom(space.room());
                var waiting = pool.submit(() -> occupancy.occupy(application));
                // 在发起整室占用的事务真正等待当前房间锁后，才登记并预约第二个座位。
                waitForBlockedTransaction();
                var added = catalog.createSeat(admin.id(), space.room(),
                        new SeatRequest("02", "新增座位", "NORMAL", List.of()));
                reservations.reserve(admin.id(), new ReserveSeat(space.campus(), added.id(), start, end));
                return waiting;
            });
            assertThat(result.get(5, TimeUnit.SECONDS).outcome()).isEqualTo(RoomOccupancy.Outcome.CONFLICT);
        }
    }

    private void waitForBlockedTransaction() {
        await().pollInSameThread().atMost(Duration.ofSeconds(3)).pollInterval(Duration.ofMillis(10))
                .until(() -> db.queryForObject("""
                        SELECT COUNT(*) FROM information_schema.sessions WHERE blocker_id = session_id()
                        """, Long.class) > 0);
    }
}
