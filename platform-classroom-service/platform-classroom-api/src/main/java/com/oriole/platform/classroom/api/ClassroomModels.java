package com.oriole.platform.classroom.api;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;

public final class ClassroomModels {
    private ClassroomModels() {}

    public enum Status {
        FIRST_REVIEW, FINAL_REVIEW, AWAITING_SEAT_CONFIRMATION, CONFIRMED, SEAT_CONFLICT, REJECTED, EXPIRED,
        CANCELLING, CANCELLED
    }
    public enum Decision { APPROVE, REJECT }

    public record Apply(@Positive long floorId, @Positive long roomId,
            @NotBlank @Size(max = 300) String purpose,
            @NotNull LocalDateTime startsAt, @NotNull LocalDateTime endsAt) {}

    public record Review(@NotNull Decision decision, @NotBlank @Size(max = 300) String comment) {}

    public record Booking(String id, long applicantId, long roomId, String purpose,
            LocalDateTime startsAt, LocalDateTime endsAt, Status status) {}
}
