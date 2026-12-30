package com.oriole.platform;

import com.oriole.platform.booking.service.RoomOccupancyService;
import com.oriole.platform.maintenance.service.MaintenanceRoomAvailabilityService;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;

class MaintenanceDeliveryTest extends PlatformApiTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @SpyBean RoomOccupancyService rooms;
    @Autowired TransactionTemplate transaction;
    @Autowired MaintenanceRoomAvailabilityService delivery;
    @Autowired JdbcTemplate db;

    @Test
    void failedBlockRollsBackAndFailedReleaseRetriesWithTheSameVersionExactlyOnce() {
        // 只注入房间锁的短暂故障，版本、投递计数、回滚和确认全部由真实 SQL 验证。
        doThrow(new CannotAcquireLockException("test lock conflict")).doCallRealMethod()
                .doThrow(new CannotAcquireLockException("test lock conflict")).doCallRealMethod()
                .when(rooms).lockRoom(42L);
        assertThatThrownBy(() -> change(true)).isInstanceOf(CannotAcquireLockException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM maintenance_room_block_outbox", Integer.class)).isZero();
        change(true);
        long first = version();
        assertThat(first).isPositive();
        change(false);
        assertThat(version()).isEqualTo(first);
        assertThat(blocked()).isTrue();
        long releaseId = db.queryForObject("""
                SELECT id FROM maintenance_room_block_outbox
                WHERE ticket_id = 41 AND status = 'PENDING' AND attempt_count = 1
                  AND last_error = 'CannotAcquireLockException' AND next_attempt_at > updated_at
                """, Long.class);
        assertThat(releaseId).isGreaterThan(first);
        db.update("UPDATE maintenance_room_block_outbox SET next_attempt_at = ? WHERE id = ?",
                LocalDateTime.now(ZONE).minusMinutes(1), releaseId);
        assertThat(delivery.dispatchPending()).isOne();
        assertThat(delivery.dispatchPending()).isZero();
        assertThat(version()).isEqualTo(releaseId);
        assertThat(blocked()).isFalse();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM maintenance_room_block_outbox
                WHERE ticket_id = 41 AND status = 'DELIVERED' AND last_error IS NULL
                """, Integer.class)).isEqualTo(2);
    }

    private void change(boolean blocked) {
        transaction.executeWithoutResult(status -> delivery.change(41, 42, blocked, LocalDateTime.now(ZONE)));
    }

    private long version() {
        return db.queryForObject("""
                SELECT version FROM seat_room_availability_blocks
                WHERE source_type = 'M3_MAINTENANCE' AND source_id = '41' AND room_id = 42
                """, Long.class);
    }

    private boolean blocked() {
        return db.queryForObject("""
                SELECT blocked FROM seat_room_availability_blocks
                WHERE source_type = 'M3_MAINTENANCE' AND source_id = '41' AND room_id = 42
                """, Boolean.class);
    }
}
