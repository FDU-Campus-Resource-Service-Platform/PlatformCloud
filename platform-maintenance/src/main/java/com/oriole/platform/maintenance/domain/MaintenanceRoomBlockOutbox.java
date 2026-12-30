package com.oriole.platform.maintenance.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("maintenance_room_block_outbox")
public class MaintenanceRoomBlockOutbox extends AuditedEntity {

    private Long ticketId;
    private Long roomId;
    private Boolean blocked;
    private String status;
    private Integer attemptCount;
    private LocalDateTime nextAttemptAt;
    private String lastError;
}
