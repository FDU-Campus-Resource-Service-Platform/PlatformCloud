package com.oriole.platform.classroom.service;

import com.oriole.platform.classroom.api.ClassroomModels.*;
import com.oriole.platform.classroom.error.ClassroomError;
import com.oriole.platform.classroom.repository.ClassroomBookingMapper;
import com.oriole.platform.classroom.repository.ClassroomEventMapper;
import com.oriole.platform.classroom.repository.SeatDeliveryMapper.Delivery;
import com.oriole.platform.classroom.repository.SeatDeliveryMapper;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceCatalog;
import com.oriole.platform.resource.api.ResourceModels.RoomView;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class ClassroomBookingService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final ClassroomBookingMapper bookings;
    private final ResourceCatalog catalog;

    private final ClassroomEventMapper events;
    private final SeatDeliveryMapper deliveries;

    @Transactional
    public Booking apply(long applicant, Apply request) {
        if (request.startsAt().getNano() != 0 || request.endsAt().getNano() != 0
                || !request.endsAt().isAfter(request.startsAt()) || !request.startsAt().isAfter(LocalDateTime.now(ZONE))) {
            throw new ServiceException(ClassroomError.INVALID_INTERVAL);
        }
        List<RoomView> rooms;
        try {
            rooms = catalog.listRooms(request.floorId());
        } catch (ServiceException failure) {
            throw new ServiceException(ClassroomError.CATALOG_FAILED);
        }
        if (rooms == null) {
            throw new ServiceException(ClassroomError.CATALOG_FAILED);
        }
        if (rooms.stream().noneMatch(room -> room.id() == request.roomId() && "ACTIVE".equals(room.status()))) {
            throw new ServiceException(ClassroomError.UNAVAILABLE);
        }
        var booking = new Booking(UUID.randomUUID().toString(), applicant, request.roomId(), request.purpose().strip(),
                request.startsAt(), request.endsAt(), Status.FIRST_REVIEW);
        bookings.insert(booking);
        events.append(List.of(booking.id()), applicant, "SUBMITTED", "申请已提交，等待初审。", LocalDateTime.now(ZONE));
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

    @Transactional
    public Status cancel(String id, long actor) {
        var current = bookings.lockOwned(id, actor);
        if (current == null) {
            throw new ServiceException(ClassroomError.CANCEL_NOT_ALLOWED);
        }
        if (current.status() == Status.CANCELLED || current.status() == Status.CANCELLING) {
            return current.status();
        }
        LocalDateTime now = LocalDateTime.now(ZONE);
        if (!current.startsAt().isAfter(now)) {
            throw new ServiceException(ClassroomError.CANCEL_NOT_ALLOWED);
        }
        // 终审后即使尚未收到回执，M1 也可能已经写入占用。
        Status next = switch (current.status()) {
            case FIRST_REVIEW, FINAL_REVIEW -> Status.CANCELLED;
            case AWAITING_SEAT_CONFIRMATION, CONFIRMED -> Status.CANCELLING;
            default -> throw new ServiceException(ClassroomError.CANCEL_NOT_ALLOWED);
        };
        bookings.cancel(id, actor, next);
        String notice = next == Status.CANCELLED ? "申请已撤销。" : "已收到撤销申请，等待座位释放确认。";
        events.append(List.of(id), actor, next.name(), notice, now);
        log.info("classroom cancellation accepted. applicationId={} from={} to={}", id, current.status(), next);
        return next;
    }

    @Transactional
    public Status review(String id, long actor, Review review, boolean finalStage) {
        Status next = review.decision() == Decision.REJECT ? Status.REJECTED
                : finalStage ? Status.AWAITING_SEAT_CONFIRMATION : Status.FINAL_REVIEW;
        LocalDateTime now = LocalDateTime.now(ZONE);
        int changed = finalStage ? bookings.reviewFinal(id, actor, review.comment(), next, now)
                : bookings.reviewFirst(id, actor, review.comment(), next, now);
        if (changed != 1) throw new ServiceException(ClassroomError.REVIEW_CONFLICT);
        String stage = finalStage ? "终审" : "初审";
        String notice = review.decision() == Decision.REJECT ? stage + "已驳回申请。"
                : finalStage ? "终审已通过，等待座位确认。" : "初审已通过，等待终审。";
        String action = (finalStage ? "FINAL_" : "FIRST_") + review.decision().name();
        events.append(List.of(id), actor, action, notice, now);
        log.info("classroom review completed. applicationId={} status={}", id, next);
        return next;
    }

    @Transactional
    public int finishDelivery(Delivery delivery, Status next) {
        int changed = deliveries.complete(delivery.id(), delivery.status(), delivery.seatAttempts() + 1, next);
        if (changed == 0) {
            return 0;
        }
        String notice = switch (next) {
            case CONFIRMED -> "整教室预约已确认。";
            case SEAT_CONFLICT -> "所选教室或时段已有冲突，预约未成功。";
            case EXPIRED -> "预约开始前未能确认座位，申请已过期。";
            case CANCELLED -> "座位已释放，预约已撤销。";
            default -> throw new ServiceException(ClassroomError.REVIEW_CONFLICT);
        };
        events.append(List.of(delivery.id()), null, next.name(), notice, LocalDateTime.now(ZONE));
        return changed;
    }

    @Transactional
    @Scheduled(fixedDelayString = "${classroom.expiry-scan-ms:60000}")
    public void expirePending() {
        LocalDateTime now = LocalDateTime.now(ZONE);
        List<String> expired = bookings.lockExpired(now);
        if (!expired.isEmpty()) {
            bookings.expire(expired);
            events.append(expired, null, "APPROVAL_EXPIRED", "审批超时，申请已自动撤销。", now);
            log.info("classroom applications expired. count={}", expired.size());
        }
    }
}
