package com.oriole.platform.resource.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

public final class ResourceModels {

    private ResourceModels() {
    }

    public record CampusRequest(@NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 128) String name, @Size(max = 255) String address) {
    }

    public record BuildingRequest(@NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 128) String name) {
    }

    public record FloorRequest(@NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 128) String name, int sortOrder) {
    }

    public record RoomRequest(@NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 128) String name, @NotBlank @Size(max = 32) String roomType, @Positive Long organizationId) {
    }

    public record SeatRequest(@NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 128) String name, @NotBlank @Size(max = 32) String seatType,
            @Size(max = 32) List<@NotBlank @Size(max = 64) @Pattern(regexp = "[^,]+") String> features) {
    }

    public record RoomOrganizationRequest(@NotNull @Positive Long organizationId) {
    }

    public record StatusRequest(@NotBlank String status) {
    }

    public record CampusView(Long id, String code, String name, String address, String status,
            LocalDateTime createdAt) {
    }

    public record BuildingView(Long id, Long campusId, String code, String name, String status) {
    }

    public record FloorView(Long id, Long buildingId, String code, String name, int sortOrder) {
    }

    public record RoomView(Long id, Long floorId, String code, String name, String roomType, String status,
            Long organizationId) {
    }

    public record SeatView(Long id, Long roomId, String code, String name, String seatType,
            List<String> features, String status) {
    }

    public record SeatLocation(long seatId, long campusId, long roomId, String campusName, String buildingName,
            String floorName, String roomName, String seatCode) {}

    public record SeatSearchQuery(long campusId, Long buildingId, Long floorId, Long roomId,
            String seatType, String feature) {
    }
}
