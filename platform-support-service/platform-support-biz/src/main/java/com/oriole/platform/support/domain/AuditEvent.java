package com.oriole.platform.support.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("support_audit_events")
public class AuditEvent extends AuditedEntity {
    private String requestId;
    private Long actorUserId;
    private String actorName;
    private String moduleCode;
    private String actionCode;
    private String targetType;
    private String targetId;
    private String outcome;
    private String detail;
    private LocalDateTime occurredAt;
}
