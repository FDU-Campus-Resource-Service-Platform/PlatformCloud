package com.oriole.platform.booking.service;

import com.oriole.platform.booking.api.RoomOccupancy.Outcome;
import com.oriole.platform.booking.api.RoomOccupancy.Receipt;
import com.oriole.platform.booking.api.RoomOccupancy.Request;
import com.oriole.platform.booking.api.RoomOccupancy;
import com.oriole.platform.booking.error.SeatError;
import com.oriole.platform.booking.repository.ReservationMapper;
import com.oriole.platform.booking.repository.RoomOccupancyMapper;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceCatalog;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class RoomOccupancyService implements RoomOccupancy {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final RoomOccupancyMapper rooms;
    private final ReservationMapper reservations;
    private final ResourceCatalog catalog;

    // 个人预约和整室占用都先锁房间，再读最新冲突，直到事务提交才释放。
    public void lockRoom(long roomId) {
        rooms.ensureRoomLock(roomId);
        rooms.lockRoom(roomId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt release(Request request) {
        validate(request);
        lockRoom(request.roomId());
        Receipt previous = rooms.receipt(request.applicationId());
        if (previous != null) {
            replay(request, previous);
            if (previous.outcome() == Outcome.RELEASED) {
                return previous;
            }
        }
        rooms.release(request);
        log.info("room occupancy released. applicationId={} roomId={}", request.applicationId(), request.roomId());
        return new Receipt(request.applicationId(), request.roomId(), request.startsAt(), request.endsAt(), Outcome.RELEASED);
    }

    private void validate(Request request) {
        if (request.startsAt().getNano() != 0 || request.endsAt().getNano() != 0
                || !request.endsAt().isAfter(request.startsAt())) {
            throw new ServiceException(SeatError.INVALID_INTERVAL);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt occupy(Request request) {
        return occupy(request, null);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt occupy(Request request, Long applicantId) {
        validate(request);
        Receipt previous = rooms.receipt(request.applicationId());
        if (previous != null) {
            return replay(request, previous);
        }

        lockRoom(request.roomId());
        // 等待房间锁期间，另一个实例可能已经提交了同一申请的回执。
        previous = rooms.receipt(request.applicationId());
        if (previous != null) {
            return replay(request, previous);
        }
        // 已有回执优先。只有首次决定占用时才检查当前教室及原申请人的准入。
        Outcome outcome = decide(request, applicantId);
        Receipt receipt = new Receipt(request.applicationId(), request.roomId(), request.startsAt(), request.endsAt(), outcome);
        rooms.insert(receipt);
        log.info("room occupancy recorded. applicationId={} roomId={} outcome={}", request.applicationId(),
                request.roomId(), outcome);
        return receipt;
    }

    private Receipt replay(Request request, Receipt previous) {
        if (!previous.matches(request)) {
            throw new ServiceException(SeatError.APPLICATION_MISMATCH);
        }
        return previous;
    }

    private Outcome decide(Request request, Long applicantId) {
        if (!request.startsAt().isAfter(LocalDateTime.now(ZONE))) {
            return Outcome.EXPIRED;
        }
        // 在房间锁内读取完整座位，包含等锁时新增的座位和后来停用的已预约座位。
        long roomId = request.roomId();
        List<SeatView> response;
        boolean bookable;
        try {
            response = catalog.listSeats(roomId);
            bookable = catalog.lockBookableRoom(roomId, null, applicantId);
        } catch (ServiceException failure) {
            throw new ServiceException(SeatError.CATALOG_FAILED);
        }
        if (response == null
                || response.stream().anyMatch(seat -> seat.id() == null || !Long.valueOf(roomId).equals(seat.roomId()))) {
            throw new ServiceException(SeatError.CATALOG_FAILED);
        }
        if (!request.startsAt().isAfter(LocalDateTime.now(ZONE))) {
            return Outcome.EXPIRED;
        }
        if (!bookable || !rooms.blockedRooms(List.of(roomId), request.startsAt(), request.endsAt()).isEmpty()) {
            return Outcome.CONFLICT;
        }
        List<Long> seatIds = response.stream().map(SeatView::id).toList();
        if (!seatIds.isEmpty() && !reservations.occupied(seatIds, request.startsAt(), request.endsAt()).isEmpty()) {
            return Outcome.CONFLICT;
        }
        return request.startsAt().isAfter(LocalDateTime.now(ZONE)) ? Outcome.CONFIRMED : Outcome.EXPIRED;
    }
}
