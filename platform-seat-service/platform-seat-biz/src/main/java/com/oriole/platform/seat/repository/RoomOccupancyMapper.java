package com.oriole.platform.seat.repository;

import com.oriole.platform.seat.api.RoomOccupancyClient.Receipt;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;

public interface RoomOccupancyMapper {
    @Insert("""
            INSERT INTO seat_room_availability_locks (room_id) VALUES (#{roomId})
            ON DUPLICATE KEY UPDATE room_id = #{roomId}
            """)
    void ensureRoomLock(long roomId);

    @Select("SELECT room_id FROM seat_room_availability_locks WHERE room_id = #{roomId} FOR UPDATE")
    long lockRoom(long roomId);

    @Select("""
            SELECT application_id, room_id, starts_at, ends_at, outcome
            FROM seat_classroom_occupancies WHERE application_id = #{applicationId}
            """)
    Receipt receipt(String applicationId);

    @Insert("""
            INSERT INTO seat_classroom_occupancies(application_id, room_id, starts_at, ends_at, outcome)
            VALUES (#{applicationId}, #{roomId}, #{startsAt}, #{endsAt}, #{outcome})
            """)
    void insert(Receipt receipt);

    @Select("""
            <script>
            SELECT room_id FROM seat_room_availability_blocks WHERE blocked = 1 AND room_id IN
            <foreach collection="roomIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            UNION
            SELECT room_id FROM seat_classroom_occupancies
            WHERE outcome = 'CONFIRMED' AND starts_at &lt; #{endsAt} AND ends_at &gt; #{startsAt} AND room_id IN
            <foreach collection="roomIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    Set<Long> blockedRooms(List<Long> roomIds, LocalDateTime startsAt, LocalDateTime endsAt);
}
