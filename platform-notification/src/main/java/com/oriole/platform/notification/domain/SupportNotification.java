package com.oriole.platform.notification.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("support_notifications")
public class SupportNotification extends AuditedEntity {
    private Long recipientUserId;
    private String channel;
    private String title;
    private String content;
    private String status;
    private LocalDateTime sentAt;
    private LocalDateTime readAt;
}
