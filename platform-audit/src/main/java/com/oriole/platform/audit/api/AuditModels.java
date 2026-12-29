package com.oriole.platform.audit.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.Map;

public final class AuditModels {

    private AuditModels() {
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
