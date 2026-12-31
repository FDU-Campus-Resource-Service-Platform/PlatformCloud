package com.oriole.platform.booking.service;

import com.oriole.platform.booking.api.ReservationModels.BookingView;
import com.oriole.platform.booking.api.ReservationModels.Reservation;
import com.oriole.platform.booking.api.ReservationModels.ReserveSeat;
import com.oriole.platform.booking.api.ReservationModels.Source;
import com.oriole.platform.booking.api.ReservationModels.Statistics;
import com.oriole.platform.booking.api.ReservationModels.Status;
import com.oriole.platform.booking.error.SeatError;
import com.oriole.platform.booking.repository.ReservationMapper;
import com.oriole.platform.booking.repository.RoomOccupancyMapper;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceCatalog;
import com.oriole.platform.resource.api.ResourceModels.SeatLocation;
import com.oriole.platform.resource.api.ResourceModels.SeatSearchQuery;
import com.oriole.platform.resource.api.ResourceModels.SeatView;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class ReservationService {
    private final BookingRules rules;
    private final BookingEvents events;
    private final ResourceCatalog catalog;
    private final ReservationMapper reservations;
    private final RoomOccupancyMapper rooms;
    private final RoomOccupancyService occupancy;

    public record AvailableSeats(List<SeatView> seats, Long nextAfterId, Map<Long, SeatLocation> locations) {
    }

    public AvailableSeats search(SeatSearchQuery query, Long viewerId,
            LocalDateTime startsAt, LocalDateTime endsAt, long afterId, int size) {
        rules.validateInterval(startsAt, endsAt);
        if (afterId < 0 || size < 1 || size > 100) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        List<SeatView> candidates = catalog.activeSeats(query, null, viewerId, afterId, size + 1);
        boolean hasMore = candidates.size() > size;
        List<SeatView> page = hasMore ? candidates.subList(0, size) : candidates;
        if (page.isEmpty()) {
            return new AvailableSeats(List.of(), null, Map.of());
        }
        Set<Long> busy = reservations.occupied(page.stream().map(SeatView::id).toList(), startsAt, endsAt);
        Set<Long> blocked = rooms.blockedRooms(page.stream().map(SeatView::roomId).distinct().toList(), startsAt, endsAt);
        var available = page.stream()
                .filter(seat -> !blocked.contains(seat.roomId()) && !busy.contains(seat.id())).toList();
        return new AvailableSeats(available, hasMore ? page.getLast().id() : null,
                locations(available.stream().map(SeatView::id).toList()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Reservation reserve(long userId, ReserveSeat request) {
        rules.validateInterval(request.startsAt(), request.endsAt());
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
        // 相同用户预约不同房间时也要串行检查。主键冲突更新会持有用户行锁。
        reservations.lockUser(userId);
        reservations.ensureLock(request.seatId());
        reservations.lockSeat(request.seatId());
        rules.validateInterval(request.startsAt(), request.endsAt());
        Reservation existing = reservations.overlapping(request.seatId(), request.startsAt(), request.endsAt());
        if (existing != null) {
            if (existing.userId() == userId && existing.startsAt().equals(request.startsAt())
                    && existing.endsAt().equals(request.endsAt())) {
                return existing;
            }
            throw new ServiceException(SeatError.OVERLAP);
        }
        if (reservations.conflictingUserBookings(userId, request.startsAt(), request.endsAt()) > 0) {
            throw new ServiceException(SeatError.USER_OVERLAP);
        }
        var deadline = request.startsAt().plusMinutes(rules.graceMinutes());
        Reservation booking = new Reservation(UUID.randomUUID().toString(), userId, request.seatId(),
                request.startsAt(), request.endsAt(), Status.BOOKED,
                request.startsAt().minusMinutes(rules.checkInEarlyMinutes()),
                deadline.isBefore(request.endsAt()) ? deadline : request.endsAt(), null, null, null);
        reservations.insert(booking);
        events.audit(booking, "RESERVED", BookingRules.now());
        log.info("seat reservation created. reservationId={} seatId={} userId={}", booking.id(), booking.seatId(), userId);
        return booking;
    }

    public List<BookingView> mine(long userId, int page, int size, boolean violationsOnly) {
        if (page < 1 || size < 1 || size > 100) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        var rows = reservations.mine(userId, violationsOnly, (long) (page - 1) * size, size);
        var places = locations(rows.stream().map(Reservation::seatId).distinct().toList());
        return rows.stream().map(row -> new BookingView(row, places.get(row.seatId()))).toList();
    }

    private Map<Long, SeatLocation> locations(List<Long> ids) {
        return catalog.locations(ids).stream().collect(Collectors.toMap(SeatLocation::seatId, Function.identity()));
    }

    public Statistics statistics(LocalDate date) {
        return reservations.statistics(date.atStartOfDay(), date.plusDays(1).atStartOfDay());
    }

    public List<Source> sources(long seatId, LocalDateTime start, LocalDateTime end, int page) {
        if (!start.isBefore(end) || page < 1) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        long room = catalog.roomIdOfSeat(seatId).orElseThrow(() -> new ServiceException(SeatError.UNAVAILABLE));
        return reservations.sources(seatId, room, start, end, (page - 1L) * 100);
    }
}
