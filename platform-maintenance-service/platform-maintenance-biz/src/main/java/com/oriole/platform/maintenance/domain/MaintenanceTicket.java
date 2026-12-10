package com.oriole.platform.maintenance.domain;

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
    private LocalDateTime escalatedAt;
    private Integer escalationLevel;
    private String repairNote;
    private String acceptanceComment;
    private LocalDateTime closedAt;
    private Integer rating;
    private String evaluationComment;
    private LocalDateTime evaluatedAt;
}
