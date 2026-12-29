package com.oriole.platform.booking.repository;

import com.oriole.platform.booking.api.ReservationModels.Reservation;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReservationMapper {
    @Insert("""
            INSERT INTO seat_reservation_locks (seat_id) VALUES (#{seatId})
            ON DUPLICATE KEY UPDATE seat_id = #{seatId}
            """)
    void ensureLock(long seatId);

    @Select("SELECT seat_id FROM seat_reservation_locks WHERE seat_id = #{seatId} FOR UPDATE")
    long lockSeat(long seatId);

    @Select("""
            <script>
            SELECT DISTINCT seat_id FROM seat_reservations
            WHERE starts_at &lt; #{endsAt} AND ends_at &gt; #{startsAt} AND seat_id IN
            <foreach collection="seatIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    Set<Long> occupied(List<Long> seatIds, LocalDateTime startsAt, LocalDateTime endsAt);

    @Select("""
            SELECT id, user_id, seat_id, starts_at, ends_at FROM seat_reservations
            WHERE seat_id = #{seatId} AND starts_at < #{endsAt} AND ends_at > #{startsAt} LIMIT 1
            """)
    Reservation overlapping(long seatId, LocalDateTime startsAt, LocalDateTime endsAt);

    @Insert("""
            INSERT INTO seat_reservations (id, user_id, seat_id, starts_at, ends_at)
            VALUES (#{id}, #{userId}, #{seatId}, #{startsAt}, #{endsAt})
            """)
    void insert(Reservation reservation);

    @Select("""
            SELECT id, user_id, seat_id, starts_at, ends_at FROM seat_reservations
            WHERE user_id = #{userId} ORDER BY starts_at DESC, id DESC LIMIT #{size} OFFSET #{offset}
            """)
    List<Reservation> mine(long userId, long offset, int size);
}
