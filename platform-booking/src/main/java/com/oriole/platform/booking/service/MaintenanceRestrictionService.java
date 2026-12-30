package com.oriole.platform.booking.service;

import com.oriole.platform.booking.api.MaintenanceRestriction;
import com.oriole.platform.booking.error.SeatError;
import com.oriole.platform.booking.repository.MaintenanceRestrictionMapper;
import com.oriole.platform.common.core.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class MaintenanceRestrictionService implements MaintenanceRestriction {
    private final RoomOccupancyService rooms;
    private final MaintenanceRestrictionMapper restrictions;

    // 外层验收事务可在解除失败时保留待重试记录，限制写入本身必须完整回滚。
    @Override
    @Transactional(propagation = Propagation.NESTED, isolation = Isolation.READ_COMMITTED)
    public void apply(Change change) {
        rooms.lockRoom(change.roomId());
        String sourceId = Long.toString(change.ticketId());
        var current = restrictions.lockSource(sourceId);
        if (current == null) {
            // 先收到解除也要记下版本，阻止迟到的下架请求重新封锁房间。
            restrictions.insert(change.roomId(), sourceId, change.version(), change.blocked());
        } else {
            if (current.roomId() != change.roomId()
                    || (current.version() == change.version() && current.blocked() != change.blocked())) {
                throw new ServiceException(SeatError.BLOCK_VERSION_CONFLICT);
            }
            if (current.version() >= change.version()) {
                return;
            }
            restrictions.update(sourceId, change.version(), change.blocked());
        }
        log.info("maintenance restriction applied. roomId={} ticketId={} version={} blocked={}",
                change.roomId(), change.ticketId(), change.version(), change.blocked());
    }
}
