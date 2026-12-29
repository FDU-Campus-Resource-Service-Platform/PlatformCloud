package com.oriole.platform.booking.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDateTime;

public final class ReservationModels {
    private ReservationModels() {
    }

    public record ReserveSeat(@Positive long campusId, @Positive long seatId,
            @NotNull LocalDateTime startsAt, @NotNull LocalDateTime endsAt) {
    }

    public record Reservation(String id, long userId, long seatId, LocalDateTime startsAt, LocalDateTime endsAt) {
    }
}
