package com.oriole.platform.seat.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.seat.api.SeatAvailabilityModels.RoomAvailabilityBlockRequest;
import com.oriole.platform.seat.error.SeatError;
import com.oriole.platform.seat.service.SeatRoomAvailabilityService;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seat/internal/room-availability-blocks")
public class SeatRoomAvailabilityController {

    private final SeatRoomAvailabilityService availability;
    private final String integrationToken;

    public SeatRoomAvailabilityController(SeatRoomAvailabilityService availability,
            @Value("${seat.integration-token:}") String integrationToken) {
        this.availability = availability;
        this.integrationToken = integrationToken;
    }

    @PostMapping
    public R<Void> setBlock(@RequestHeader(name = "X-Platform-Internal-Token", required = false) String token,
            @Valid @RequestBody RoomAvailabilityBlockRequest request) {
        if (integrationToken.isBlank() || token == null || token.isBlank()
                || !MessageDigest.isEqual(integrationToken.getBytes(StandardCharsets.UTF_8),
                        token.getBytes(StandardCharsets.UTF_8))) {
            throw new ServiceException(SeatError.INTERNAL_TOKEN_INVALID);
        }
        availability.setBlock(request);
        return R.ok();
    }
}
