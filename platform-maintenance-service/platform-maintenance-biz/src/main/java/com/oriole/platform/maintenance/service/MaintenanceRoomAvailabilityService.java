package com.oriole.platform.maintenance.service;

import com.oriole.platform.common.api.R;
import com.oriole.platform.maintenance.domain.MaintenanceRoomBlockOutbox;
import com.oriole.platform.maintenance.repository.MaintenanceRoomBlockOutboxMapper;
import com.oriole.platform.seat.api.SeatAvailabilityClient;
import com.oriole.platform.seat.api.SeatAvailabilityModels.RoomAvailabilityBlockRequest;
import java.time.LocalDateTime;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class MaintenanceRoomAvailabilityService {

    private static final int BATCH_SIZE = 100;

    private final MaintenanceRoomBlockOutboxMapper outboxMapper;
    private final SeatAvailabilityClient seatClient;
    private final String seatIntegrationToken;

    public MaintenanceRoomAvailabilityService(MaintenanceRoomBlockOutboxMapper outboxMapper,
            SeatAvailabilityClient seatClient,
            @Value("${seat.integration-token:}") String seatIntegrationToken) {
        this.outboxMapper = outboxMapper;
        this.seatClient = seatClient;
        this.seatIntegrationToken = seatIntegrationToken;
    }

    public void enqueue(long ticketId, long roomId, boolean blocked) {
        MaintenanceRoomBlockOutbox outbox = new MaintenanceRoomBlockOutbox();
        outbox.setTicketId(ticketId);
        outbox.setRoomId(roomId);
        outbox.setBlocked(blocked);
        outbox.setStatus("PENDING");
        outbox.setAttemptCount(0);
        outbox.setNextAttemptAt(LocalDateTime.now());
        outboxMapper.insert(outbox);
    }

    public int dispatchPending() {
        List<MaintenanceRoomBlockOutbox> pending = outboxMapper.findPending(LocalDateTime.now(), BATCH_SIZE);
        int delivered = 0;
        for (MaintenanceRoomBlockOutbox operation : pending) {
            try {
                R<Void> response = seatClient.setRoomAvailabilityBlock(seatIntegrationToken,
                        new RoomAvailabilityBlockRequest(operation.getRoomId(), "M3_MAINTENANCE",
                                String.valueOf(operation.getTicketId()), operation.getId(), operation.getBlocked()));
                if (response == null || response.code() == null || response.code() != 200) {
                    throw new IllegalStateException("M1 rejected the room availability update");
                }
                if (outboxMapper.markDelivered(operation.getId(), LocalDateTime.now()) > 0) {
                    delivered++;
                }
            } catch (RuntimeException exception) {
                int attempts = operation.getAttemptCount() + 1;
                long retryDelaySeconds = Math.min(300, 1L << Math.min(attempts, 8));
                LocalDateTime retryAt = LocalDateTime.now().plusSeconds(retryDelaySeconds);
                outboxMapper.scheduleRetry(operation.getId(), attempts, retryAt,
                        exception.getClass().getSimpleName(), LocalDateTime.now());
                log.warn("maintenance room availability delivery failed. outboxId={} ticketId={} attempt={}",
                        operation.getId(), operation.getTicketId(), attempts, exception);
            }
        }
        return delivered;
    }
}
