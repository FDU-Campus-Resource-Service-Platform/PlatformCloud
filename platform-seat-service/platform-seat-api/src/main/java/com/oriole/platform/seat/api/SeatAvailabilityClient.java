package com.oriole.platform.seat.api;

import com.oriole.platform.common.api.R;
import com.oriole.platform.seat.api.SeatAvailabilityModels.RoomAvailabilityBlockRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "platform-seat-service", url = "${seat.service-url:}")
public interface SeatAvailabilityClient {

    @PostMapping("/api/seat/internal/room-availability-blocks")
    R<Void> setRoomAvailabilityBlock(
            @RequestHeader("X-Platform-Internal-Token") String internalToken,
            @RequestBody RoomAvailabilityBlockRequest request);
}
