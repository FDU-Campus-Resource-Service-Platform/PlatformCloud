package com.oriole.platform.booking.repository;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface MaintenanceRestrictionMapper {
    record State(long roomId, long version, boolean blocked) {}

    @Select("""
            SELECT room_id, version, blocked FROM seat_room_availability_blocks
            WHERE source_type = 'M3_MAINTENANCE' AND source_id = #{sourceId} FOR UPDATE
            """)
    State lockSource(String sourceId);

    @Insert("""
            INSERT INTO seat_room_availability_blocks (room_id, source_type, source_id, version, blocked)
            VALUES (#{roomId}, 'M3_MAINTENANCE', #{sourceId}, #{version}, #{blocked})
            """)
    void insert(long roomId, String sourceId, long version, boolean blocked);

    @Update("""
            UPDATE seat_room_availability_blocks SET version = #{version}, blocked = #{blocked}
            WHERE source_type = 'M3_MAINTENANCE' AND source_id = #{sourceId}
            """)
    void update(String sourceId, long version, boolean blocked);
}
