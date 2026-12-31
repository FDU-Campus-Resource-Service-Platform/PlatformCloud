package com.oriole.platform.booking.api;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.oriole.platform.resource.api.ResourceModels.SeatLocation;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.LocalDateTime;

public final class ReservationModels {
    private ReservationModels() {
    }

    public record ReserveSeat(@Positive long campusId, @Positive long seatId,
            @NotNull LocalDateTime startsAt, @NotNull LocalDateTime endsAt) {
    }

    public enum Status { BOOKED, CHECKED_IN, CANCELLED, NO_SHOW, EXCUSED, LEGACY }

    public record Reservation(String id, long userId, long seatId, LocalDateTime startsAt, LocalDateTime endsAt,
            Status status, LocalDateTime checkInFrom, LocalDateTime deadline, LocalDateTime checkedInAt,
            LocalDateTime releasedAt, LocalDateTime remindedAt) {
    }

    public record BookingView(@JsonUnwrapped Reservation reservation,
            SeatLocation location) {}

    public record Statistics(long total, long attended, long noShows, long cancelled, long excused) {}

    public record Source(String type, String sourceId, LocalDateTime startsAt, LocalDateTime endsAt) {}
}
