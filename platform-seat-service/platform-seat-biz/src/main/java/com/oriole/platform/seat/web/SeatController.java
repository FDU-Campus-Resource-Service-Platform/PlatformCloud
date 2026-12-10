package com.oriole.platform.seat.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import com.oriole.platform.identity.api.IdentityModels.UserView;
import com.oriole.platform.seat.api.ReservationModels.Reservation;
import com.oriole.platform.seat.api.ReservationModels.ReserveSeat;
import com.oriole.platform.seat.service.ReservationService;
import com.oriole.platform.seat.service.ReservationService.AvailableSeats;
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
    private final IdentityAuthorizationClient identity;
    private final ReservationService reservations;

    @GetMapping("/search")
    public R<AvailableSeats> search(@RequestParam long campusId, @RequestParam(required = false) Long buildingId,
            @RequestParam(required = false) Long floorId, @RequestParam(required = false) Long roomId,
            @RequestParam(required = false) String seatType, @RequestParam LocalDateTime startsAt,
            @RequestParam LocalDateTime endsAt, @RequestParam(defaultValue = "0") long afterId,
            @RequestParam(defaultValue = "50") int size) {
        return R.ok(reservations.search(campusId, buildingId, floorId, roomId, seatType, startsAt, endsAt, afterId, size));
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
        R<UserView> user = identity.currentUser(authorization);
        if (!Integer.valueOf(200).equals(user.code())) {
            return new R<>(user.code(), user.key(), user.msg(), null);
        }
        return R.ok(action.apply(user.data().id()));
    }
}
