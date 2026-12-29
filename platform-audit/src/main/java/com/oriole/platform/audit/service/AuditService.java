package com.oriole.platform.audit.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oriole.platform.audit.api.AuditModels.AuditEventRequest;
import com.oriole.platform.audit.api.AuditModels.AuditEventView;
import com.oriole.platform.audit.api.AuditTrail;
import com.oriole.platform.audit.domain.AuditEvent;
import com.oriole.platform.audit.error.AuditError;
import com.oriole.platform.audit.repository.AuditEventMapper;
import com.oriole.platform.common.core.exception.ServiceException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuditService implements AuditTrail {

    private static final TypeReference<Map<String, Object>> DETAIL_TYPE = new TypeReference<>() { };

    private final AuditEventMapper auditEventMapper;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public AuditEventView recordAuditEvent(AuditEventRequest request) {
        AuditEvent event = new AuditEvent();
        event.setRequestId(request.requestId());
        event.setActorUserId(request.actorUserId());
        event.setActorName(request.actorName());
        event.setModuleCode(request.moduleCode());
        event.setActionCode(request.actionCode());
        event.setTargetType(request.targetType());
        event.setTargetId(request.targetId());
        event.setOutcome(request.outcome());
        event.setDetail(serialize(request.detail()));
        event.setOccurredAt(request.occurredAt());
        auditEventMapper.insert(event);
        return toAuditEventView(event);
    }

    public List<AuditEventView> searchAuditEvents(Long actorUserId, String moduleCode, String actionCode,
            String targetType, String targetId, long page, long size) {
        return auditEventMapper.search(actorUserId, moduleCode, actionCode, targetType, targetId,
                Math.toIntExact(size), (page - 1) * size).stream().map(this::toAuditEventView).toList();
    }

    private String serialize(Map<String, Object> detail) {
        if (detail == null || detail.isEmpty()) return null;
        try {
            return objectMapper.writeValueAsString(detail);
        } catch (JsonProcessingException exception) {
            throw new ServiceException(AuditError.INVALID_AUDIT_DETAIL_STORAGE, "存储的审计详情格式无效");
        }
    }

    private Map<String, Object> deserialize(String detail) {
        if (detail == null || detail.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(detail, DETAIL_TYPE);
        } catch (JsonProcessingException exception) {
            throw new ServiceException(AuditError.INVALID_AUDIT_DETAIL_STORAGE, "存储的审计详情格式无效");
        }
    }

    private AuditEventView toAuditEventView(AuditEvent event) {
        return new AuditEventView(event.getId(), event.getRequestId(), event.getActorUserId(), event.getActorName(),
                event.getModuleCode(), event.getActionCode(), event.getTargetType(), event.getTargetId(),
                event.getOutcome(), deserialize(event.getDetail()), event.getOccurredAt());
    }
}
