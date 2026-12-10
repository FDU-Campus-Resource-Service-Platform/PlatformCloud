package com.oriole.platform.seat.repository;

import com.oriole.platform.seat.domain.SeatRoomAvailabilityBlock;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface SeatRoomAvailabilityBlockMapper {

    @Insert("INSERT INTO seat_room_availability_locks (room_id) VALUES (#{roomId}) "
            + "ON DUPLICATE KEY UPDATE room_id = #{roomId}")
    void ensureRoomLock(@Param("roomId") long roomId);

    @Select("SELECT room_id FROM seat_room_availability_locks WHERE room_id = #{roomId} FOR UPDATE")
    long lockRoom(@Param("roomId") long roomId);

    @Select("SELECT id, room_id, source_type, source_id, version, blocked "
            + "FROM seat_room_availability_blocks WHERE source_type = #{sourceType} "
            + "AND source_id = #{sourceId} FOR UPDATE")
    SeatRoomAvailabilityBlock findBySourceForUpdate(@Param("sourceType") String sourceType,
            @Param("sourceId") String sourceId);

    @Insert("INSERT INTO seat_room_availability_blocks "
            + "(room_id, source_type, source_id, version, blocked) "
            + "VALUES (#{roomId}, #{sourceType}, #{sourceId}, #{version}, #{blocked})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(SeatRoomAvailabilityBlock block);

    @Update("UPDATE seat_room_availability_blocks SET room_id = #{roomId}, version = #{version}, "
            + "blocked = #{blocked}, updated_at = CURRENT_TIMESTAMP WHERE id = #{id}")
    int update(SeatRoomAvailabilityBlock block);

    @Select("SELECT COUNT(*) FROM seat_room_availability_blocks WHERE room_id = #{roomId} AND blocked = 1")
    int countActiveBlocks(@Param("roomId") long roomId);

    @Select("""
            <script>
            SELECT DISTINCT room_id FROM seat_room_availability_blocks
            WHERE blocked = 1 AND room_id IN
            <foreach collection="roomIds" item="roomId" open="(" separator="," close=")">
                #{roomId}
            </foreach>
            </script>
            """)
    Set<Long> findBlockedRoomIds(@Param("roomIds") List<Long> roomIds);
}
