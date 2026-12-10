package com.oriole.platform.maintenance.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

@Data
@TableName("maintenance_ticket_events")
public class MaintenanceTicketEvent {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long ticketId;
    private Long actorUserId;
    private String action;
    private String fromStatus;
    private String toStatus;
    private String comment;
    private LocalDateTime occurredAt;
}
