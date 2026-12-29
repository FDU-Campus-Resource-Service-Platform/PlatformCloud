package com.oriole.platform.notification.api;

import com.oriole.platform.audit.api.AuditModels.AuditEventRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public final class NotificationModels {

    private NotificationModels() {
    }

    public record NotificationRequest(@NotNull Long recipientUserId, @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 10000) String content, @Size(max = 32) String channel) {
    }

    /** 联合投递使用 audit.moduleCode 和 audit.requestId 作为幂等键。 */
    public record Publication(@NotNull @Valid NotificationRequest notification, @NotNull @Valid AuditEventRequest audit) {}

    public record NotificationView(Long id, Long recipientUserId, String channel, String title, String content,
            String status, LocalDateTime sentAt, LocalDateTime readAt, LocalDateTime createdAt) {
    }
}
