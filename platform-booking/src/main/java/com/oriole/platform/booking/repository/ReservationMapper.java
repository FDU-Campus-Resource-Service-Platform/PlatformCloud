package com.oriole.platform.booking.repository;

import com.oriole.platform.booking.api.ReservationModels.Reservation;
import com.oriole.platform.booking.api.ReservationModels.Source;
import com.oriole.platform.booking.api.ReservationModels.Statistics;
import com.oriole.platform.booking.api.ReservationModels.Status;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ReservationMapper {
    String FIELDS = "id, user_id, seat_id, starts_at, ends_at, status, check_in_from, deadline, "
            + "checked_in_at, released_at, reminded_at";

    @Insert("""
            INSERT INTO seat_user_locks (user_id) VALUES (#{userId})
            ON DUPLICATE KEY UPDATE user_id = #{userId}
            """)
    void lockUser(long userId);

    @Select("""
            SELECT COUNT(*) FROM seat_reservations
            WHERE user_id = #{userId} AND released_at IS NULL AND starts_at < #{endsAt} AND ends_at > #{startsAt}
            """)
    int conflictingUserBookings(long userId, LocalDateTime startsAt, LocalDateTime endsAt);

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
            WHERE released_at IS NULL AND starts_at &lt; #{endsAt} AND ends_at &gt; #{startsAt} AND seat_id IN
            <foreach collection="seatIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    Set<Long> occupied(List<Long> seatIds, LocalDateTime startsAt, LocalDateTime endsAt);

    @Select("SELECT " + FIELDS + " FROM seat_reservations WHERE seat_id = #{seatId} AND released_at IS NULL "
            + "AND starts_at < #{endsAt} AND ends_at > #{startsAt} LIMIT 1")
    Reservation overlapping(long seatId, LocalDateTime startsAt, LocalDateTime endsAt);

    @Insert("""
            INSERT INTO seat_reservations (id, user_id, seat_id, starts_at, ends_at, status, check_in_from, deadline)
            VALUES (#{id}, #{userId}, #{seatId}, #{startsAt}, #{endsAt}, #{status}, #{checkInFrom}, #{deadline})
            """)
    void insert(Reservation reservation);

    @Select("SELECT " + FIELDS + " FROM seat_reservations WHERE id=#{id}")
    Reservation find(String id);

    @Select("SELECT " + FIELDS + " FROM seat_reservations WHERE id=#{id} FOR UPDATE")
    Reservation lock(String id);

    @Select("SELECT " + FIELDS + " FROM seat_reservations WHERE user_id=#{userId} "
            + "AND (#{violationsOnly}=FALSE OR status='NO_SHOW') "
            + "ORDER BY starts_at DESC, id DESC LIMIT #{size} OFFSET #{offset}")
    List<Reservation> mine(long userId, boolean violationsOnly, long offset, int size);

    @Update("""
            UPDATE seat_reservations SET status=#{status}, checked_in_at=#{checkedInAt}, released_at=#{releasedAt}
            WHERE id=#{id}
            """)
    void transition(String id, Status status, LocalDateTime checkedInAt, LocalDateTime releasedAt);

    @Update("UPDATE seat_reservations SET reminded_at=#{now} WHERE id=#{id}")
    void markReminded(String id, LocalDateTime now);

    @Select("""
            SELECT id FROM seat_reservations WHERE status='BOOKED'
              AND (deadline <= #{now} OR (reminded_at IS NULL AND starts_at > #{now} AND starts_at <= #{until}))
            ORDER BY deadline, id LIMIT 100
            """)
    List<String> due(LocalDateTime now, LocalDateTime until);

    @Select("""
            SELECT COUNT(*) AS total, COUNT(checked_in_at) AS attended,
                COUNT(CASE WHEN status='NO_SHOW' THEN 1 END) AS no_shows,
                COUNT(CASE WHEN status='CANCELLED' THEN 1 END) AS cancelled,
                COUNT(CASE WHEN status='EXCUSED' THEN 1 END) AS excused
            FROM seat_reservations WHERE starts_at >= #{from} AND starts_at < #{until}
            """)
    Statistics statistics(LocalDateTime from, LocalDateTime until);

    @Select("""
            SELECT 'PERSONAL' AS source_type, id, starts_at, ends_at FROM seat_reservations
              WHERE seat_id=#{seatId} AND released_at IS NULL AND starts_at < #{end} AND ends_at > #{start}
            UNION ALL
            SELECT 'CLASSROOM', application_id, starts_at, ends_at FROM seat_classroom_occupancies o
              WHERE room_id=#{roomId} AND outcome='CONFIRMED' AND starts_at < #{end} AND ends_at > #{start}
              AND NOT EXISTS (SELECT 1 FROM seat_classroom_releases r WHERE r.application_id=o.application_id)
            UNION ALL
            SELECT source_type, source_id, NULL, NULL FROM seat_room_availability_blocks
              WHERE room_id=#{roomId} AND blocked=1
            ORDER BY 1, 2 LIMIT 100 OFFSET #{offset}
            """)
    List<Source> sources(long seatId, long roomId, LocalDateTime start, LocalDateTime end, long offset);
}
