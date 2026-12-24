package com.oriole.platform.seat.service;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceCatalogClient;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import com.oriole.platform.seat.api.ReservationModels.Reservation;
import com.oriole.platform.seat.api.ReservationModels.ReserveSeat;
import com.oriole.platform.seat.error.SeatError;
import com.oriole.platform.seat.repository.ReservationMapper;
import com.oriole.platform.seat.repository.RoomOccupancyMapper;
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
    private final ResourceCatalogClient catalog;
    private final ReservationMapper reservations;
    private final RoomOccupancyMapper rooms;
    private final RoomOccupancyService occupancy;

    public record AvailableSeats(List<SeatView> seats, Long nextAfterId) {
    }

    public AvailableSeats search(long campusId, Long buildingId, Long floorId, Long roomId, String seatType,
            LocalDateTime startsAt, LocalDateTime endsAt, long afterId, int size) {
        validateInterval(startsAt, endsAt);
        if (afterId < 0 || size < 1 || size > 100) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        List<SeatView> candidates = catalogSeats(catalog.activeSeats(campusId, buildingId, floorId, roomId,
                seatType, null, afterId, size + 1));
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
        SeatView seat = catalogSeats(catalog.activeSeats(request.campusId(), null, null, null, null,
                request.seatId(), 0, 1)).stream().findFirst().orElseThrow(() -> new ServiceException(SeatError.UNAVAILABLE));
        occupancy.lockRoom(seat.roomId());
        if (!rooms.blockedRooms(List.of(seat.roomId()), request.startsAt(), request.endsAt()).isEmpty()) {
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

    private static List<SeatView> catalogSeats(R<List<SeatView>> response) {
        if (response == null || !Integer.valueOf(200).equals(response.code()) || response.data() == null) {
            throw new ServiceException(SeatError.CATALOG_FAILED);
        }
        return response.data();
    }

    private static void validateInterval(LocalDateTime startsAt, LocalDateTime endsAt) {
        if (startsAt.getNano() != 0 || endsAt.getNano() != 0 || !endsAt.isAfter(startsAt)
                || !startsAt.isAfter(LocalDateTime.now(ZoneId.of("Asia/Shanghai")))) {
            throw new ServiceException(SeatError.INVALID_INTERVAL);
        }
    }
}
