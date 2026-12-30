package com.oriole.platform.maintenance.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketStatus;
import com.oriole.platform.maintenance.domain.MaintenanceTicket;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface MaintenanceTicketMapper extends BaseMapper<MaintenanceTicket> {

    @Select("SELECT * FROM maintenance_tickets WHERE id = #{ticketId} FOR UPDATE")
    MaintenanceTicket selectForUpdate(@Param("ticketId") long ticketId);

    @Select("SELECT * FROM maintenance_tickets "
            + "WHERE reporter_user_id = #{userId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<MaintenanceTicket> listByReporter(@Param("userId") long userId,
            @Param("limit") long limit, @Param("offset") long offset);

    @Select("""
            SELECT * FROM maintenance_tickets
            WHERE assigned_technician_user_id = #{userId} AND status <> 'CLOSED'
            ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}
            """)
    List<MaintenanceTicket> listAssigned(@Param("userId") long userId,
            @Param("limit") long limit, @Param("offset") long offset);

    @Select("""
            SELECT id, assigned_technician_user_id, room_id, seat_id, title, description,
                   urgency, status, escalated_at, deadline_at, created_at
            FROM maintenance_tickets WHERE status = #{status}
            ORDER BY deadline_at, id LIMIT #{limit} OFFSET #{offset}
            """)
    List<MaintenanceTicket> listForDispatch(@Param("status") TicketStatus status,
            @Param("limit") long limit, @Param("offset") long offset);

    @Select("""
            SELECT id FROM maintenance_tickets
            WHERE status <> 'CLOSED' AND escalated_at IS NULL AND deadline_at <= #{now}
            ORDER BY deadline_at, id LIMIT #{limit}
            """)
    List<Long> findExpired(@Param("now") LocalDateTime now, @Param("limit") int limit);

    @Update("UPDATE maintenance_tickets SET escalated_at = #{now}, "
            + "escalation_level = escalation_level + 1, updated_at = #{now} "
            + "WHERE id = #{ticketId} AND status <> 'CLOSED' AND escalated_at IS NULL AND deadline_at <= #{now}")
    int markEscalated(@Param("ticketId") long ticketId, @Param("now") LocalDateTime now);
}
