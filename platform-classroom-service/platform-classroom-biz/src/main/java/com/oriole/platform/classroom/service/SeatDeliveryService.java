package com.oriole.platform.classroom.service;

import com.oriole.platform.classroom.api.ClassroomModels.Status;
import com.oriole.platform.classroom.repository.SeatDeliveryMapper;
import com.oriole.platform.classroom.repository.SeatDeliveryMapper.Delivery;
import com.oriole.platform.common.api.R;
import com.oriole.platform.seat.api.RoomOccupancyClient;
import com.oriole.platform.seat.api.RoomOccupancyClient.Receipt;
import com.oriole.platform.seat.api.RoomOccupancyClient.Request;
import feign.FeignException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class SeatDeliveryService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final SeatDeliveryMapper deliveries;
    private final RoomOccupancyClient seats;
    private final String token;
    private final ClassroomBookingService bookings;

    public SeatDeliveryService(SeatDeliveryMapper deliveries, RoomOccupancyClient seats,
            ClassroomBookingService bookings, @Value("${seat.classroom-token:}") String token) {
        this.bookings = bookings;
        this.deliveries = deliveries;
        this.seats = seats;
        this.token = token;
        if (token.isBlank()) {
            log.warn("room occupancy delivery paused. reason=missing_classroom_token");
        }
    }

    @Scheduled(fixedDelayString = "${classroom.seat-scan-ms:3000}")
    public void dispatch() {
        if (token.isBlank()) {
            return;
        }
        var batch = deliveries.due(LocalDateTime.now(ZONE));
        if (batch.isEmpty()) {
            return;
        }
        long started = System.nanoTime();
        int completed = 0;
        log.info("room occupancy delivery started. count={}", batch.size());
        for (Delivery delivery : batch) {
            completed += deliver(delivery);
        }
        log.info("room occupancy delivery finished. count={} completed={} elapsedMs={}",
                batch.size(), completed, (System.nanoTime() - started) / 1_000_000);
    }

    private int deliver(Delivery delivery) {
        LocalDateTime now = LocalDateTime.now(ZONE);
        long delaySeconds = Math.min(300, 10L << Math.min(delivery.seatAttempts(), 5));
        if (deliveries.claim(delivery.id(), delivery.status(), delivery.seatAttempts(), now,
                now.plusSeconds(delaySeconds)) == 0) {
            return 0;
        }
        // 即使已到开场时间也向 M1 重放，避免把回执丢失的成功占用误判为超时。
        Request request = new Request(delivery.id(), delivery.roomId(), delivery.startsAt(), delivery.endsAt());
        boolean releasing = delivery.status() == Status.CANCELLING;
        R<Receipt> response;
        try {
            response = releasing ? seats.release(token, request) : seats.occupy(token, request);
        } catch (FeignException e) {
            log.warn("room occupancy retry scheduled. applicationId={} delaySeconds={}", delivery.id(), delaySeconds, e);
            return 0;
        }
        if (response == null || !Integer.valueOf(200).equals(response.code()) || response.data() == null
                || !response.data().matches(request) || response.data().outcome() == null
                || releasing != (response.data().outcome() == RoomOccupancyClient.Outcome.RELEASED)) {
            log.warn("invalid room occupancy receipt. applicationId={} code={} delaySeconds={}",
                    delivery.id(), response == null ? null : response.code(), delaySeconds);
            return 0;
        }
        Status status = switch (response.data().outcome()) {
            case CONFIRMED -> Status.CONFIRMED;
            case CONFLICT -> Status.SEAT_CONFLICT;
            case EXPIRED -> Status.EXPIRED;
            case RELEASED -> Status.CANCELLED;
        };
        return bookings.finishDelivery(delivery, status);
    }
}
