package com.oriole.platform.resource.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.resource.domain.Room;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RoomMapper extends BaseMapper<Room> {

    @Update("UPDATE resource_rooms SET organization_id = #{organizationId} WHERE id = #{roomId}")
    int setOrganization(long roomId, Long organizationId);

    @Update("UPDATE resource_rooms SET status = #{status} WHERE id = #{roomId}")
    int setStatus(long roomId, String status);
}
