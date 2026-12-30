package com.oriole.platform;

import com.oriole.platform.booking.api.MaintenanceRestriction;
import com.oriole.platform.booking.api.MaintenanceRestriction.Change;
import com.oriole.platform.booking.api.RoomOccupancy;
import com.oriole.platform.common.core.exception.ServiceException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MaintenanceRestrictionTest extends PlatformApiTest {
    @Autowired MaintenanceRestriction restrictions;
    @Autowired RoomOccupancy occupancy;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate transaction;

    @Test
    void releaseWinsAgainstLateBlocksAndConflictingReplays() {
        var released = new Change(401, 451, 3, false);
        restrictions.apply(released);
        restrictions.apply(released);
        restrictions.apply(new Change(401, 451, 2, true));
        for (var invalid : new Change[]{new Change(401, 451, 3, true), new Change(402, 451, 4, true)}) {
            assertThatThrownBy(() -> restrictions.apply(invalid)).isInstanceOfSatisfying(ServiceException.class,
                    e -> assertThat(e.getErrorResult().getCode()).isEqualTo(7118));
        }
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM seat_room_availability_blocks
                WHERE source_type = 'M3_MAINTENANCE' AND source_id = '451'
                  AND room_id = 401 AND version = 3 AND blocked = 0
                """, Integer.class)).isOne();
    }

    @Test
    void blockSharesTheCallerTransaction() {
        transaction.executeWithoutResult(status -> {
            restrictions.apply(new Change(403, 452, 1, true));
            assertThat(activeBlocks(403)).isOne();
            status.setRollbackOnly();
        });
        assertThat(activeBlocks(403)).isZero();
    }

    @Test
    void repairsAndClassroomOccupancyCanOnlyReleaseTheirOwnSource() {
        var room = space(bootstrap());
        var start = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusDays(2).withNano(0);
        var end = start.plusHours(2);
        String search = "/api/seat/search?campusId=" + room.campus() + "&startsAt=" + start + "&endsAt=" + end;
        var approved = new RoomOccupancy.Request(UUID.randomUUID().toString(), room.room(), start, end);
        assertThat(occupancy.occupy(approved).outcome()).isEqualTo(RoomOccupancy.Outcome.CONFIRMED);
        restrictions.apply(new Change(room.room(), 501, 1, true));
        restrictions.apply(new Change(room.room(), 502, 2, true));
        restrictions.apply(new Change(room.room(), 501, 3, false));
        assertThat(activeBlocks(room.room())).isOne();
        var later = new RoomOccupancy.Request(UUID.randomUUID().toString(), room.room(), end, end.plusHours(1));
        assertThat(occupancy.occupy(later).outcome()).isEqualTo(RoomOccupancy.Outcome.CONFLICT);
        restrictions.apply(new Change(room.room(), 502, 4, false));
        assertThat(activeBlocks(room.room())).isZero();
        assertThat(get(null, search).get("seats")).isEmpty();
        occupancy.release(approved);
        assertThat(get(null, search).at("/seats/0/id").asLong()).isEqualTo(room.seat());
    }

    private int activeBlocks(long roomId) {
        return db.queryForObject("""
                SELECT COUNT(*) FROM seat_room_availability_blocks WHERE room_id = ? AND blocked = 1
                """, Integer.class, roomId);
    }
}
