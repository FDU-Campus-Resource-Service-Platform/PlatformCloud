package com.oriole.platform.resource.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.resource.api.ResourceModels.SeatLocation;
import com.oriole.platform.resource.api.ResourceModels.SeatSearchQuery;
import com.oriole.platform.resource.domain.Seat;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SeatMapper extends BaseMapper<Seat> {

    @Select("""
            <script>
            SELECT s.id AS seat_id, b.campus_id, r.id AS room_id, c.name AS campus_name, b.name AS building_name,
                   f.name AS floor_name, r.name AS room_name, s.code AS seat_code
            FROM resource_seats s JOIN resource_rooms r ON r.id=s.room_id
            JOIN resource_floors f ON f.id=r.floor_id JOIN resource_buildings b ON b.id=f.building_id
            JOIN resource_campuses c ON c.id=b.campus_id WHERE s.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<SeatLocation> locations(List<Long> ids);

    @Select("SELECT room_id FROM resource_seats WHERE id = #{seatId}")
    Long roomIdOfSeat(long seatId);

    @Select({"<script>",
            "SELECT s.* FROM resource_seats s",
            "JOIN resource_rooms r ON r.id = s.room_id",
            "JOIN resource_floors f ON f.id = r.floor_id",
            "JOIN resource_buildings b ON b.id = f.building_id",
            "WHERE b.campus_id = #{query.campusId}",
            "<if test='query.buildingId != null'>AND b.id = #{query.buildingId}</if>",
            "<if test='query.floorId != null'>AND f.id = #{query.floorId}</if>",
            "<if test='query.roomId != null'>AND r.id = #{query.roomId}</if>",
            "<if test=\"query.seatType != null and query.seatType != ''\">AND s.seat_type = #{query.seatType}</if>",
            "<if test=\"status != null and status != ''\">AND s.status = #{status}</if>",
            "<if test='query.feature != null'>",
            "AND LOCATE(CONCAT(',', #{query.feature}, ','), CONCAT(',', s.features, ',')) &gt; 0",
            "</if>",
            "AND (r.organization_id IS NULL",
            "<if test='!organizationIds.isEmpty()'>",
            "OR r.organization_id IN",
            "<foreach collection='organizationIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>",
            "</if>)",
            "<if test='seatId != null'>AND s.id = #{seatId}</if>",
            "<choose><when test='afterId != null'>",
            "AND s.id &gt; #{afterId} AND r.status = 'ACTIVE' AND b.status = 'ACTIVE'",
            "AND EXISTS (SELECT 1 FROM resource_campuses c WHERE c.id = b.campus_id AND c.status = 'ACTIVE')",
            "ORDER BY s.id LIMIT #{limit}",
            "</when><otherwise>ORDER BY b.id, f.sort_order, r.code, s.code</otherwise></choose>",
            "</script>"})
    List<Seat> searchSeats(@Param("query") SeatSearchQuery query, @Param("status") String status,
            @Param("seatId") Long seatId, @Param("organizationIds") List<Long> organizationIds,
            @Param("afterId") Long afterId, @Param("limit") Integer limit);
}
