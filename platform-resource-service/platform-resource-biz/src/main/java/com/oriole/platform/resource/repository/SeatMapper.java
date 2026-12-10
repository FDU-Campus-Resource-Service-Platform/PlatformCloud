package com.oriole.platform.resource.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.resource.domain.Seat;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.util.List;

@Mapper
public interface SeatMapper extends BaseMapper<Seat> {

    @Select({"<script>",
            "SELECT s.* FROM resource_seats s",
            "JOIN resource_rooms r ON r.id = s.room_id",
            "JOIN resource_floors f ON f.id = r.floor_id",
            "JOIN resource_buildings b ON b.id = f.building_id",
            "WHERE b.campus_id = #{campusId}",
            "<if test='buildingId != null'>AND b.id = #{buildingId}</if>",
            "<if test='floorId != null'>AND f.id = #{floorId}</if>",
            "<if test='roomId != null'>AND r.id = #{roomId}</if>",
            "<if test=\"seatType != null and seatType != ''\">AND s.seat_type = #{seatType}</if>",
            "<if test=\"status != null and status != ''\">AND s.status = #{status}</if>",
            "<if test='seatId != null'>AND s.id = #{seatId}</if>",
            "<choose><when test='afterId != null'>",
            "AND s.id &gt; #{afterId} AND r.status = 'ACTIVE' AND b.status = 'ACTIVE'",
            "AND EXISTS (SELECT 1 FROM resource_campuses c WHERE c.id = b.campus_id AND c.status = 'ACTIVE')",
            "ORDER BY s.id LIMIT #{limit}",
            "</when><otherwise>ORDER BY b.id, f.sort_order, r.code, s.code</otherwise></choose>",
            "</script>"})
    List<Seat> searchSeats(@Param("campusId") long campusId, @Param("buildingId") Long buildingId,
            @Param("floorId") Long floorId, @Param("roomId") Long roomId,
            @Param("seatType") String seatType, @Param("status") String status, @Param("seatId") Long seatId,
            @Param("afterId") Long afterId, @Param("limit") Integer limit);
}
