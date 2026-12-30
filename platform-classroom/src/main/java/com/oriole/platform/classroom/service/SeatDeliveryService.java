package com.oriole.platform.classroom.service;

import com.oriole.platform.booking.api.RoomOccupancy.Receipt;
import com.oriole.platform.booking.api.RoomOccupancy.Request;
import com.oriole.platform.booking.api.RoomOccupancy;
import com.oriole.platform.classroom.api.ClassroomModels.Status;
import com.oriole.platform.classroom.repository.SeatDeliveryMapper.Delivery;
import com.oriole.platform.classroom.repository.SeatDeliveryMapper;
import com.oriole.platform.common.core.exception.ServiceException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class SeatDeliveryService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final SeatDeliveryMapper deliveries;
    private final RoomOccupancy seats;
    private final ClassroomBookingService bookings;

    public SeatDeliveryService(SeatDeliveryMapper deliveries, RoomOccupancy seats,
            ClassroomBookingService bookings) {
        this.bookings = bookings;
        this.deliveries = deliveries;
        this.seats = seats;
    }

    @Scheduled(fixedDelayString = "${classroom.seat-scan-ms:3000}")
    public void dispatch() {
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
        Receipt response;
        try {
            response = releasing ? seats.release(request) : seats.occupy(request, delivery.applicantId());
        } catch (DataAccessException | ServiceException e) {
            log.warn("room occupancy retry scheduled. applicationId={} delaySeconds={} cause={}",
                    delivery.id(), delaySeconds, e.getClass().getSimpleName());
            return 0;
        }
        if (response == null
                || !response.matches(request) || response.outcome() == null
                || releasing != (response.outcome() == RoomOccupancy.Outcome.RELEASED)) {
            log.warn("invalid room occupancy receipt. applicationId={} delaySeconds={}",
                    delivery.id(), delaySeconds);
            return 0;
        }
        Status status = switch (response.outcome()) {
            case CONFIRMED -> Status.CONFIRMED;
            case CONFLICT -> Status.SEAT_CONFLICT;
            case EXPIRED -> Status.EXPIRED;
            case RELEASED -> Status.CANCELLED;
        };
        return bookings.finishDelivery(delivery, status);
    }
}
