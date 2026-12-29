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
        // 目录已是本地查询。在房间锁内读最新座位，覆盖等待期间新增且已被个人预约的座位。
        List<Long> seatIds = request.startsAt().isAfter(LocalDateTime.now(ZONE))
                ? roomSeatIds(request.roomId()) : List.of();
        Outcome outcome = decide(request, seatIds);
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

    private List<Long> roomSeatIds(long roomId) {
        // 包含停用座位，避免覆盖此前已受理的个人预约。
        List<SeatView> response;
        try {
            response = catalog.listSeats(roomId);
        } catch (ServiceException failure) {
            throw new ServiceException(SeatError.CATALOG_FAILED);
        }
        if (response == null
                || response.stream().anyMatch(seat -> seat.id() == null || !Long.valueOf(roomId).equals(seat.roomId()))) {
            throw new ServiceException(SeatError.CATALOG_FAILED);
        }
        return response.stream().map(SeatView::id).toList();
    }

    private Outcome decide(Request request, List<Long> seatIds) {
        if (!request.startsAt().isAfter(LocalDateTime.now(ZONE))) {
            return Outcome.EXPIRED;
        }
        if (!rooms.blockedRooms(List.of(request.roomId()), request.startsAt(), request.endsAt()).isEmpty()) {
            return Outcome.CONFLICT;
        }
        if (!seatIds.isEmpty() && !reservations.occupied(seatIds, request.startsAt(), request.endsAt()).isEmpty()) {
            return Outcome.CONFLICT;
        }
        return request.startsAt().isAfter(LocalDateTime.now(ZONE)) ? Outcome.CONFIRMED : Outcome.EXPIRED;
    }
}
