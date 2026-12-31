package com.oriole.platform.booking.service;

import com.oriole.platform.booking.api.ReservationModels.Reservation;
import com.oriole.platform.booking.api.ReservationModels.Status;
import com.oriole.platform.booking.error.SeatError;
import com.oriole.platform.booking.repository.ReservationMapper;
import com.oriole.platform.booking.repository.RoomOccupancyMapper;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.resource.api.ResourceCatalog;
import com.oriole.platform.resource.api.ResourceModels.SeatSearchQuery;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AttendanceService {
    private final ReservationMapper reservations;
    private final ResourceCatalog catalog;
    private final RoomOccupancyService occupancy;
    private final RoomOccupancyMapper rooms;
    private final BookingEvents events;
    private final BookingRules rules;

    // 先锁房间再锁预约，和整室占用、维修写入保持一致。锁后再取服务器时间。
    private Reservation locked(String id, Long owner) {
        Reservation row = reservations.find(id);
        if (row == null || (owner != null && owner != row.userId())) {
            throw new ServiceException(SeatError.NOT_FOUND);
        }
        catalog.roomIdOfSeat(row.seatId()).ifPresent(occupancy::lockRoom);
        return reservations.lock(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Reservation checkIn(long owner, String id) {
        var row = locked(id, owner);
        if (row.status() == Status.CHECKED_IN) return row;
        var now = BookingRules.now();
        if (row.status() != Status.BOOKED || now.isBefore(row.checkInFrom()) || !now.isBefore(row.deadline())) {
            throw new ServiceException(SeatError.CHECK_IN_CLOSED);
        }
        if (unavailable(row)) throw new ServiceException(SeatError.UNAVAILABLE);
        reservations.transition(id, Status.CHECKED_IN, now, null);
        events.audit(row, "CHECKED_IN", now);
        return reservations.lock(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Reservation cancel(long owner, String id) {
        var row = locked(id, owner);
        if (row.status() == Status.CANCELLED) return row;
        var now = BookingRules.now();
        if ((row.status() != Status.BOOKED && row.status() != Status.LEGACY) || !now.isBefore(row.startsAt())) {
            throw new ServiceException(SeatError.CANNOT_CANCEL);
        }
        reservations.transition(id, Status.CANCELLED, null, now);
        events.audit(row, "CANCELLED", now);
        return reservations.lock(id);
    }

    private boolean unavailable(Reservation row) {
        var locations = catalog.locations(List.of(row.seatId()));
        if (locations.isEmpty()) return true;
        var place = locations.getFirst();
        var query = new SeatSearchQuery(place.campusId(), null, null, place.roomId(), null, null);
        return !rooms.blockedRooms(List.of(place.roomId()), row.startsAt(), row.endsAt()).isEmpty()
                || !catalog.lockBookableRoom(place.roomId(), null, row.userId())
                || catalog.activeSeats(query, row.seatId(), row.userId(), 0, 1).isEmpty();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void process(String id) {
        var row = locked(id, null);
        if (row.status() != Status.BOOKED) return;
        var now = BookingRules.now();
        if (!now.isBefore(row.deadline())) {
            boolean excused = unavailable(row);
            Status status = excused ? Status.EXCUSED : Status.NO_SHOW;
            reservations.transition(id, status, null, now);
            events.notifyUser(row, status.name(), excused ? "座位不可用" : "座位预约签到超时",
                    excused ? "座位或房间不可用，已免记违约。" : "未按时签到，本次已记违约并释放座位。", now);
        } else if (row.remindedAt() == null && now.isBefore(row.startsAt())
                && !now.plusMinutes(rules.reminderMinutes()).isBefore(row.startsAt())) {
            reservations.markReminded(id, now);
            events.notifyUser(row, "REMINDER", "自习座位预约即将开始",
                    "请于 " + row.deadline().toString().replace('T', ' ') + " 前签到。", now);
        }
    }
}
