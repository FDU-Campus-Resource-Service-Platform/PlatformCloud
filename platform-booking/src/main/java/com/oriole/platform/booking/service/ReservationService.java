package com.oriole.platform.booking.service;

import com.oriole.platform.booking.api.ReservationModels.Reservation;
import com.oriole.platform.booking.api.ReservationModels.ReserveSeat;
import com.oriole.platform.booking.error.SeatError;
import com.oriole.platform.booking.repository.ReservationMapper;
import com.oriole.platform.booking.repository.RoomOccupancyMapper;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceCatalog;
import com.oriole.platform.resource.api.ResourceModels.SeatSearchQuery;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class ReservationService {
    private final ResourceCatalog catalog;
    private final ReservationMapper reservations;
    private final RoomOccupancyMapper rooms;
    private final RoomOccupancyService occupancy;

    public record AvailableSeats(List<SeatView> seats, Long nextAfterId) {
    }

    public AvailableSeats search(SeatSearchQuery query, Long viewerId,
            LocalDateTime startsAt, LocalDateTime endsAt, long afterId, int size) {
        validateInterval(startsAt, endsAt);
        if (afterId < 0 || size < 1 || size > 100) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        List<SeatView> candidates = catalog.activeSeats(query, null, viewerId, afterId, size + 1);
        boolean hasMore = candidates.size() > size;
        List<SeatView> page = hasMore ? candidates.subList(0, size) : candidates;
        if (page.isEmpty()) {
            return new AvailableSeats(List.of(), null);
        }
        Set<Long> busy = reservations.occupied(page.stream().map(SeatView::id).toList(), startsAt, endsAt);
        Set<Long> blocked = rooms.blockedRooms(page.stream().map(SeatView::roomId).distinct().toList(), startsAt, endsAt);
        return new AvailableSeats(page.stream()
                .filter(seat -> !blocked.contains(seat.roomId()) && !busy.contains(seat.id())).toList(),
                hasMore ? page.getLast().id() : null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Reservation reserve(long userId, ReserveSeat request) {
        validateInterval(request.startsAt(), request.endsAt());
        long roomId = catalog.roomIdOfSeat(request.seatId())
                .orElseThrow(() -> new ServiceException(SeatError.UNAVAILABLE));
        occupancy.lockRoom(roomId);
        // 在等待房间锁期间，管理员可能已停用座位或调整院系归属。
        var query = new SeatSearchQuery(request.campusId(), null, null, null, null, null);
        if (catalog.activeSeats(query, request.seatId(), userId, 0, 1).stream()
                .noneMatch(seat -> seat.roomId() == roomId && seat.id() == request.seatId())) {
            throw new ServiceException(SeatError.UNAVAILABLE);
        }
        if (!rooms.blockedRooms(List.of(roomId), request.startsAt(), request.endsAt()).isEmpty()) {
            throw new ServiceException(SeatError.OVERLAP);
        }
        // 空座位也须有一行可锁；跨实例请求在同一事务内依次查重、写入。
        reservations.ensureLock(request.seatId());
        reservations.lockSeat(request.seatId());
        validateInterval(request.startsAt(), request.endsAt());
        Reservation existing = reservations.overlapping(request.seatId(), request.startsAt(), request.endsAt());
        if (existing != null) {
            if (existing.userId() == userId && existing.startsAt().equals(request.startsAt())
                    && existing.endsAt().equals(request.endsAt())) {
                return existing;
            }
            throw new ServiceException(SeatError.OVERLAP);
        }
        Reservation booking = new Reservation(UUID.randomUUID().toString(), userId, request.seatId(),
                request.startsAt(), request.endsAt());
        reservations.insert(booking);
        log.info("seat reservation created. reservationId={} seatId={} userId={}", booking.id(), booking.seatId(), userId);
        return booking;
    }

    public List<Reservation> mine(long userId, int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        return reservations.mine(userId, (long) (page - 1) * size, size);
    }

    private static void validateInterval(LocalDateTime startsAt, LocalDateTime endsAt) {
        if (startsAt.getNano() != 0 || endsAt.getNano() != 0 || !endsAt.isAfter(startsAt)
                || !startsAt.isAfter(LocalDateTime.now(ZoneId.of("Asia/Shanghai")))) {
            throw new ServiceException(SeatError.INVALID_INTERVAL);
        }
    }
}
