package com.oriole.platform.seat.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class SeatAvailabilityModels {

    private SeatAvailabilityModels() {
    }

    /**
     * M1 tracks each block by sourceType/sourceId. Repeating a version is idempotent;
     * an older version must not overwrite a newer one. Removing one source never
     * clears unrelated reservation, approval, or maintenance blocks.
     */
    public record RoomAvailabilityBlockRequest(@NotNull @Positive Long roomId,
            @NotBlank @Size(max = 32) String sourceType,
            @NotBlank @Size(max = 128) String sourceId,
            @NotNull @Positive Long version,
            @NotNull Boolean blocked) {
    }
}
