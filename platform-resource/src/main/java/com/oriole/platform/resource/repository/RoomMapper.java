package com.oriole.platform.resource.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.resource.domain.Room;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RoomMapper extends BaseMapper<Room> {

    // 外层只锁目标房间，避免同校区不同房间的预约争用同一行。
    @Select("""
            SELECT r.* FROM resource_rooms r
            WHERE r.id = #{roomId} AND r.status = 'ACTIVE' AND EXISTS (
                SELECT 1 FROM resource_floors f
                JOIN resource_buildings b ON b.id = f.building_id
                JOIN resource_campuses c ON c.id = b.campus_id
                WHERE f.id = r.floor_id AND b.status = 'ACTIVE' AND c.status = 'ACTIVE'
            ) FOR UPDATE
            """)
    Room lockActiveRoom(long roomId);

    @Update("UPDATE resource_rooms SET organization_id = #{organizationId} WHERE id = #{roomId}")
    int setOrganization(long roomId, Long organizationId);

    @Update("UPDATE resource_rooms SET status = #{status} WHERE id = #{roomId}")
    int setStatus(long roomId, String status);
}
