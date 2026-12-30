package com.oriole.platform.maintenance.service;

import com.oriole.platform.booking.api.MaintenanceRestriction;
import com.oriole.platform.booking.api.MaintenanceRestriction.Change;
import com.oriole.platform.maintenance.domain.MaintenanceRoomBlockOutbox;
import com.oriole.platform.maintenance.repository.MaintenanceRoomBlockOutboxMapper;
import java.time.LocalDateTime;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class MaintenanceRoomAvailabilityService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int BATCH_SIZE = 100;

    private final MaintenanceRoomBlockOutboxMapper outbox;
    private final MaintenanceRestriction restrictions;

    @Transactional(propagation = Propagation.MANDATORY)
    public void change(long ticketId, long roomId, boolean blocked, LocalDateTime now) {
        var operation = new MaintenanceRoomBlockOutbox();
        operation.setTicketId(ticketId);
        operation.setRoomId(roomId);
        operation.setBlocked(blocked);
        operation.setStatus("PENDING");
        operation.setAttemptCount(0);
        operation.setNextAttemptAt(now);
        operation.setCreatedAt(now);
        operation.setUpdatedAt(now);
        outbox.insert(operation);

        // 下架必须与开工一起提交。验收解除如遇临时锁冲突，保留原限制和重试记录。
        if (!deliver(operation) && blocked) {
            throw new IllegalStateException("Maintenance cannot start without a room restriction");
        }
    }

    @Scheduled(fixedDelayString = "${maintenance.room-sync.scan-delay-ms:30000}")
    public int dispatchPending() {
        var pending = outbox.findPending(LocalDateTime.now(ZONE), BATCH_SIZE);
        int delivered = 0;
        for (var operation : pending) {
            if (deliver(operation)) {
                delivered++;
            }
        }
        return delivered;
    }

    private boolean deliver(MaintenanceRoomBlockOutbox operation) {
        try {
            restrictions.apply(new Change(operation.getRoomId(), operation.getTicketId(),
                    operation.getId(), operation.getBlocked()));
        } catch (TransientDataAccessException failure) {
            if (operation.getBlocked()) {
                throw failure;
            }
            LocalDateTime now = LocalDateTime.now(ZONE);
            int attempts = operation.getAttemptCount() + 1;
            long delay = Math.min(300, 1L << Math.min(attempts, 9));
            String cause = failure.getClass().getSimpleName();
            if (outbox.scheduleRetry(operation.getId(), attempts, now.plusSeconds(delay), cause, now) == 1) {
                log.warn("maintenance release retry scheduled. outboxId={} ticketId={} attempt={} delaySeconds={} cause={}",
                        operation.getId(), operation.getTicketId(), attempts, delay, cause);
            }
            return false;
        }
        // 重试时可能已有其他实例确认，同一版本重放不会触发二次解除。
        return outbox.markDelivered(operation.getId(), LocalDateTime.now(ZONE)) == 1;
    }
}
