package com.oriole.platform.booking.repository;

import com.oriole.platform.booking.api.RoomOccupancy.Receipt;
import com.oriole.platform.booking.api.RoomOccupancy.Request;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RoomOccupancyMapper {
    @Insert("""
            INSERT INTO seat_room_availability_locks (room_id) VALUES (#{roomId})
            ON DUPLICATE KEY UPDATE room_id = #{roomId}
            """)
    void ensureRoomLock(long roomId);

    @Select("SELECT room_id FROM seat_room_availability_locks WHERE room_id = #{roomId} FOR UPDATE")
    long lockRoom(long roomId);

    @Select("""
            SELECT application_id, room_id, starts_at, ends_at, 'RELEASED' AS outcome
            FROM seat_classroom_releases WHERE application_id = #{applicationId}
            UNION ALL
            SELECT application_id, room_id, starts_at, ends_at, outcome
            FROM seat_classroom_occupancies WHERE application_id = #{applicationId}
              AND NOT EXISTS (SELECT 1 FROM seat_classroom_releases WHERE application_id = #{applicationId})
            """)
    Receipt receipt(String applicationId);

    @Insert("""
            INSERT INTO seat_classroom_occupancies(application_id, room_id, starts_at, ends_at, outcome)
            VALUES (#{applicationId}, #{roomId}, #{startsAt}, #{endsAt}, #{outcome})
            """)
    void insert(Receipt receipt);

    @Insert("""
            INSERT INTO seat_classroom_releases(application_id, room_id, starts_at, ends_at)
            VALUES (#{applicationId}, #{roomId}, #{startsAt}, #{endsAt})
            """)
    void release(Request request);

    @Select("""
            <script>
            SELECT room_id FROM seat_room_availability_blocks WHERE blocked = 1 AND room_id IN
            <foreach collection="roomIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            UNION
            SELECT room_id FROM seat_classroom_occupancies o
            WHERE outcome = 'CONFIRMED' AND starts_at &lt; #{endsAt} AND ends_at &gt; #{startsAt}
              AND NOT EXISTS (SELECT 1 FROM seat_classroom_releases r WHERE r.application_id = o.application_id)
              AND room_id IN
            <foreach collection="roomIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    Set<Long> blockedRooms(List<Long> roomIds, LocalDateTime startsAt, LocalDateTime endsAt);
}
