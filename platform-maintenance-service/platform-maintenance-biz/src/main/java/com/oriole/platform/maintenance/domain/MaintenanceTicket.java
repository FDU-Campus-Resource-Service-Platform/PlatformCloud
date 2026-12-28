package com.oriole.platform.maintenance.domain;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import com.oriole.platform.maintenance.api.MaintenanceModels.TicketStatus;
import com.oriole.platform.maintenance.api.MaintenanceModels.Urgency;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("maintenance_tickets")
public class MaintenanceTicket extends AuditedEntity {

    private Long reporterUserId;
    private Long assignedTechnicianUserId;
    private Long roomId;
    private Long seatId;
    private String title;
    private String description;
    private Urgency urgency;
    private TicketStatus status;
    private LocalDateTime deadlineAt;
    // 验收退回开启下一轮维修，必须把上一轮升级时间明确写回 NULL。
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime escalatedAt;
    private Integer escalationLevel;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String repairNote;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String acceptanceComment;
    private LocalDateTime closedAt;
    private Integer rating;
    private String evaluationComment;
    private LocalDateTime evaluatedAt;
}
