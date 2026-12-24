package com.oriole.platform.seat.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.seat.api.RoomOccupancyClient;
import com.oriole.platform.seat.api.RoomOccupancyClient.Receipt;
import com.oriole.platform.seat.api.RoomOccupancyClient.Request;
import com.oriole.platform.seat.error.SeatError;
import com.oriole.platform.seat.service.RoomOccupancyService;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RoomOccupancyController {
    private final RoomOccupancyService service;
    private final String token;

    public RoomOccupancyController(RoomOccupancyService service, @Value("${seat.classroom-token:}") String token) {
        this.service = service;
        this.token = token;
    }

    @PostMapping(RoomOccupancyClient.PATH)
    public R<Receipt> occupy(@RequestHeader(name = RoomOccupancyClient.TOKEN_HEADER, required = false) String supplied,
            @Valid @RequestBody Request request) {
        requireToken(supplied);
        return R.ok(service.occupy(request));
    }

    @PostMapping(RoomOccupancyClient.PATH + "/release")
    public R<Receipt> release(@RequestHeader(name = RoomOccupancyClient.TOKEN_HEADER, required = false) String supplied,
            @Valid @RequestBody Request request) {
        requireToken(supplied);
        return R.ok(service.release(request));
    }

    private void requireToken(String supplied) {
        if (token.isBlank() || supplied == null || !MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new ServiceException(SeatError.INTERNAL_TOKEN_INVALID);
        }
    }
}
