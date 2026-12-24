package com.oriole.platform.support.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.Map;

public final class SupportModels {

    private SupportModels() {
    }

    public record NotificationRequest(@NotNull Long recipientUserId, @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 10000) String content, @Size(max = 32) String channel) {
    }

    /** 联合投递使用 audit.moduleCode 和 audit.requestId 作为幂等键。 */
    public record Publication(@NotNull @Valid NotificationRequest notification, @NotNull @Valid AuditEventRequest audit) {}

    public record NotificationView(Long id, Long recipientUserId, String channel, String title, String content,
            String status, LocalDateTime sentAt, LocalDateTime readAt, LocalDateTime createdAt) {
    }

    public record AuditEventRequest(@Size(max = 64) String requestId, Long actorUserId,
            @Size(max = 128) String actorName, @NotBlank @Size(max = 64) String moduleCode,
            @NotBlank @Size(max = 128) String actionCode, @Size(max = 64) String targetType,
            @Size(max = 128) String targetId, @NotBlank @Size(max = 24) String outcome,
            Map<String, Object> detail, @NotNull LocalDateTime occurredAt) {
    }

    public record AuditEventView(Long id, String requestId, Long actorUserId, String actorName,
            String moduleCode, String actionCode, String targetType, String targetId,
            String outcome, Map<String, Object> detail, LocalDateTime occurredAt) {
    }

    public record AuditQuery(Long actorUserId, String moduleCode, String actionCode,
            String targetType, String targetId, long page, long size) {
    }
}
