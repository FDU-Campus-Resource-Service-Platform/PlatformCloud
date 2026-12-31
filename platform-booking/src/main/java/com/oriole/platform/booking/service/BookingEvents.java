package com.oriole.platform.booking.service;

import com.oriole.platform.audit.api.AuditModels.AuditEventRequest;
import com.oriole.platform.audit.api.AuditTrail;
import com.oriole.platform.booking.api.ReservationModels.Reservation;
import com.oriole.platform.notification.api.NotificationModels.NotificationRequest;
import com.oriole.platform.notification.api.NotificationModels.Publication;
import com.oriole.platform.notification.api.NotificationPublisher;
import java.time.LocalDateTime;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class BookingEvents {
    private final NotificationPublisher messages;
    private final AuditTrail trail;

    void audit(Reservation row, String action, LocalDateTime now) {
        trail.recordAuditEvent(event(row, action, row.userId(), now));
    }

    void notifyUser(Reservation row, String action, String title, String message, LocalDateTime now) {
        var notice = new NotificationRequest(row.userId(), title,
                "座位 #" + row.seatId() + "，" + row.startsAt().toString().replace('T', ' ') + " 开始。" + message, "IN_APP");
        messages.publish(new Publication(notice, event(row, action, null, now)));
    }

    private AuditEventRequest event(Reservation row, String action, Long actor, LocalDateTime now) {
        return new AuditEventRequest(row.id() + "-" + action, actor, null, "M1", action, "SEAT_RESERVATION",
                row.id(), "SUCCESS", Map.of("seatId", row.seatId(), "startsAt", row.startsAt().toString(),
                "endsAt", row.endsAt().toString()), now);
    }
}
