package com.oriole.platform.booking.web;

import com.oriole.platform.booking.api.ReservationModels.Reservation;
import com.oriole.platform.booking.api.ReservationModels.ReserveSeat;
import com.oriole.platform.booking.service.ReservationService.AvailableSeats;
import com.oriole.platform.booking.service.ReservationService;
import com.oriole.platform.common.api.R;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.identity.api.IdentityAccess;
import com.oriole.platform.resource.api.ResourceModels.SeatSearchQuery;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.LongFunction;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seat")
@RequiredArgsConstructor
public class SeatController {
    private final IdentityAccess identity;
    private final ReservationService reservations;

    @GetMapping("/search")
    public R<AvailableSeats> search(@RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam long campusId, @RequestParam(required = false) Long buildingId,
            @RequestParam(required = false) String feature,
            @RequestParam(required = false) Long floorId, @RequestParam(required = false) Long roomId,
            @RequestParam(required = false) String seatType, @RequestParam LocalDateTime startsAt,
            @RequestParam LocalDateTime endsAt, @RequestParam(defaultValue = "0") long afterId,
            @RequestParam(defaultValue = "50") int size) {
        Long viewer = authorization == null ? null : identity.currentUser(authorization).id();
        var query = new SeatSearchQuery(campusId, buildingId, floorId, roomId, seatType, feature);
        return R.ok(reservations.search(query, viewer, startsAt, endsAt, afterId, size));
    }

    @PostMapping("/reservations")
    public R<Reservation> reserve(@RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody ReserveSeat request) {
        return asCurrentUser(authorization, id -> reservations.reserve(id, request));
    }

    @GetMapping("/reservations/mine")
    public R<List<Reservation>> mine(@RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return asCurrentUser(authorization, id -> reservations.mine(id, page, size));
    }

    private <T> R<T> asCurrentUser(String authorization, LongFunction<T> action) {
        if (authorization == null || !authorization.startsWith("Bearer ") || authorization.substring(7).isBlank()) {
            throw new PermissionException(PermissionError.NOT_LOGIN);
        }
        return R.ok(action.apply(identity.currentUser(authorization).id()));
    }
}
