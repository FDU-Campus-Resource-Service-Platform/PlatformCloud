package com.oriole.platform.seat.service;

import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceCatalogClient;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import com.oriole.platform.seat.api.RoomOccupancyClient.Outcome;
import com.oriole.platform.seat.api.RoomOccupancyClient.Receipt;
import com.oriole.platform.seat.api.RoomOccupancyClient.Request;
import com.oriole.platform.seat.error.SeatError;
import com.oriole.platform.seat.repository.ReservationMapper;
import com.oriole.platform.seat.repository.RoomOccupancyMapper;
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
public class RoomOccupancyService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final RoomOccupancyMapper rooms;
    private final ReservationMapper reservations;
    private final ResourceCatalogClient catalog;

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

        // 远程目录查询不占用房间锁。已有回执和过期请求均可在 D 故障时直接处理。
        List<Long> seatIds = request.startsAt().isAfter(LocalDateTime.now(ZONE))
                ? roomSeatIds(request.roomId()) : List.of();
        lockRoom(request.roomId());
        // 等待房间锁期间，另一个实例可能已经提交了同一申请的回执。
        previous = rooms.receipt(request.applicationId());
        if (previous != null) {
            return replay(request, previous);
        }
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
        var response = catalog.listSeats(roomId);
        if (response == null || !Integer.valueOf(200).equals(response.code()) || response.data() == null
                || response.data().stream().anyMatch(seat -> seat.id() == null || !Long.valueOf(roomId).equals(seat.roomId()))) {
            throw new ServiceException(SeatError.CATALOG_FAILED);
        }
        return response.data().stream().map(SeatView::id).toList();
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
