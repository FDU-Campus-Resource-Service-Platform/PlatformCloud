package com.oriole.platform.classroom.web;

import com.oriole.platform.classroom.api.ClassroomModels.*;
import com.oriole.platform.classroom.api.ClassroomPermissions;
import com.oriole.platform.classroom.service.ClassroomBookingService;
import com.oriole.platform.common.api.R;
import com.oriole.platform.common.security.exception.*;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/classroom/applications")
public class ClassroomBookingController {
    private final ClassroomBookingService bookings;
    private final IdentityAuthorizationClient identity;

    @PostMapping
    public R<Booking> apply(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody @Valid Apply request) {
        return R.ok(bookings.apply(authorize(auth, ClassroomPermissions.APPLY), request));
    }

    @PostMapping("/{id}/cancel")
    public R<Status> cancel(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable String id) {
        return R.ok(bookings.cancel(id, authorize(auth, ClassroomPermissions.APPLY)));
    }

    @GetMapping("/mine")
    public R<List<Booking>> mine(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return R.ok(bookings.mine(authorize(auth, ClassroomPermissions.APPLY), page, size));
    }

    @GetMapping("/first-review")
    public R<List<Booking>> firstQueue(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return R.ok(bookings.pending(authorize(auth, ClassroomPermissions.REVIEW_FIRST), false, page, size));
    }

    @GetMapping("/final-review")
    public R<List<Booking>> finalQueue(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return R.ok(bookings.pending(authorize(auth, ClassroomPermissions.REVIEW_FINAL), true, page, size));
    }

    @PostMapping("/{id}/first-review")
    public R<Status> first(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable String id, @RequestBody @Valid Review review) {
        return R.ok(bookings.review(id, authorize(auth, ClassroomPermissions.REVIEW_FIRST), review, false));
    }

    @PostMapping("/{id}/final-review")
    public R<Status> last(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable String id, @RequestBody @Valid Review review) {
        return R.ok(bookings.review(id, authorize(auth, ClassroomPermissions.REVIEW_FINAL), review, true));
    }

    private long authorize(String auth, String permission) {
        if (auth == null || !auth.startsWith("Bearer ") || auth.substring(7).isBlank()) {
            throw new PermissionException(PermissionError.NOT_LOGIN);
        }
        var user = identity.authorize(auth, permission);
        if (user == null || !user.permitted() || user.userId() <= 0) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
        return user.userId();
    }
}
