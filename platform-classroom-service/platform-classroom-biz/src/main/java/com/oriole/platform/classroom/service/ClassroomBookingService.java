package com.oriole.platform.classroom.service;

import com.oriole.platform.classroom.api.ClassroomModels.*;
import com.oriole.platform.classroom.error.ClassroomError;
import com.oriole.platform.classroom.repository.ClassroomBookingMapper;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceCatalogClient;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class ClassroomBookingService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final ClassroomBookingMapper bookings;
    private final ResourceCatalogClient catalog;

    public Booking apply(long applicant, Apply request) {
        if (request.startsAt().getNano() != 0 || request.endsAt().getNano() != 0
                || !request.endsAt().isAfter(request.startsAt()) || !request.startsAt().isAfter(LocalDateTime.now(ZONE))) {
            throw new ServiceException(ClassroomError.INVALID_INTERVAL);
        }
        var rooms = catalog.listRooms(request.floorId());
        if (rooms == null || !Integer.valueOf(200).equals(rooms.code()) || rooms.data() == null) {
            throw new ServiceException(ClassroomError.CATALOG_FAILED);
        }
        if (rooms.data().stream().noneMatch(room -> room.id() == request.roomId() && "ACTIVE".equals(room.status()))) {
            throw new ServiceException(ClassroomError.UNAVAILABLE);
        }
        var booking = new Booking(UUID.randomUUID().toString(), applicant, request.roomId(), request.purpose().strip(),
                request.startsAt(), request.endsAt(), Status.FIRST_REVIEW);
        bookings.insert(booking);
        log.info("classroom application created. applicationId={} roomId={}", booking.id(), request.roomId());
        return booking;
    }

    public List<Booking> mine(long userId, int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        return bookings.mine(userId, size, (long) (page - 1) * size);
    }

    public List<Booking> pending(long actor, boolean finalStage, int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        return bookings.pending(actor, finalStage ? Status.FINAL_REVIEW : Status.FIRST_REVIEW,
                LocalDateTime.now(ZONE), size, (long) (page - 1) * size);
    }

    public Status review(String id, long actor, Review review, boolean finalStage) {
        Status next = review.decision() == Decision.REJECT ? Status.REJECTED
                : finalStage ? Status.AWAITING_SEAT_CONFIRMATION : Status.FINAL_REVIEW;
        LocalDateTime now = LocalDateTime.now(ZONE);
        int changed = finalStage ? bookings.reviewFinal(id, actor, review.comment(), next, now)
                : bookings.reviewFirst(id, actor, review.comment(), next, now);
        if (changed != 1) throw new ServiceException(ClassroomError.REVIEW_CONFLICT);
        log.info("classroom review completed. applicationId={} status={}", id, next);
        return next;
    }

    @Scheduled(fixedDelayString = "${classroom.expiry-scan-ms:60000}")
    public void expirePending() {
        int expired = bookings.expire(LocalDateTime.now(ZONE));
        if (expired > 0) log.info("classroom applications expired. count={}", expired);
    }
}
