package com.oriole.platform.support.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.support.api.SupportModels.Publication;
import com.oriole.platform.support.repository.PublicationMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.support.error.SupportError;
import com.oriole.platform.support.api.SupportModels.AuditEventRequest;
import com.oriole.platform.support.api.SupportModels.AuditEventView;
import com.oriole.platform.support.api.SupportModels.NotificationRequest;
import com.oriole.platform.support.api.SupportModels.NotificationView;
import com.oriole.platform.support.domain.AuditEvent;
import com.oriole.platform.support.domain.SupportNotification;
import com.oriole.platform.support.repository.AuditEventMapper;
import com.oriole.platform.support.repository.SupportNotificationMapper;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SupportService {

    private static final TypeReference<Map<String, Object>> DETAIL_TYPE = new TypeReference<>() { };

    private final SupportNotificationMapper notificationMapper;
    private final AuditEventMapper auditEventMapper;
    private final ObjectMapper objectMapper;
    private final PublicationMapper publications;

    public SupportService(SupportNotificationMapper notificationMapper, AuditEventMapper auditEventMapper,
            ObjectMapper objectMapper, PublicationMapper publications) {
        this.notificationMapper = notificationMapper;
        this.auditEventMapper = auditEventMapper;
        this.objectMapper = objectMapper;
        this.publications = publications;
    }

    // 幂等记录、通知、审计共用一个事务。响应丢失时可重放，内容不一致则拒绝。
    @Transactional
    public String publish(Publication publication) {
        String requestId = publication.audit().requestId();
        String module = publication.audit().moduleCode();
        if (requestId == null || requestId.isBlank()) {
            throw new ServiceException(CommonError.REQUEST_PARAM_REQUIRED_MISSING);
        }
        String fingerprint;
        try {
            byte[] payload = objectMapper.writer(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                    .writeValueAsBytes(publication);
            fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
        } catch (JsonProcessingException e) {
            throw new ServiceException(SupportError.INVALID_AUDIT_DETAIL);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
        publications.ensure(module, requestId, fingerprint);
        var current = publications.lock(module, requestId);
        if (!current.fingerprint().equals(fingerprint)) {
            throw new ServiceException(SupportError.PUBLICATION_CONFLICT);
        }
        if (current.delivered() == 0) {
            sendNotification(publication.notification());
            recordAuditEvent(publication.audit());
            publications.markDelivered(module, requestId);
        }
        return requestId;
    }

    @Transactional
    public NotificationView sendNotification(NotificationRequest request) {
        SupportNotification notification = new SupportNotification();
        notification.setRecipientUserId(request.recipientUserId());
        notification.setChannel(request.channel() == null || request.channel().isBlank()
                ? "IN_APP" : request.channel());
        notification.setTitle(request.title());
        notification.setContent(request.content());
        notification.setStatus("UNREAD");
        notificationMapper.insert(notification);
        return toNotificationView(notification);
    }

    public List<NotificationView> listInbox(long userId, long page, long size) {
        long offset = (page - 1) * size;
        return notificationMapper.selectInbox(userId, Math.toIntExact(size), offset)
                .stream().map(this::toNotificationView).toList();
    }

    @Transactional
    public NotificationView markRead(long userId, long notificationId) {
        int changed = notificationMapper.markRead(notificationId, userId);
        if (changed == 0) {
            SupportNotification notification = notificationMapper.selectOne(new QueryWrapper<SupportNotification>()
                    .eq("id", notificationId).eq("recipient_user_id", userId));
            if (notification == null) {
                throw new ServiceException(SupportError.NOTIFICATION_NOT_FOUND);
            }
            return toNotificationView(notification);
        }
        return toNotificationView(notificationMapper.selectById(notificationId));
    }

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
            throw new ServiceException(SupportError.INVALID_AUDIT_DETAIL_STORAGE, "存储的审计详情格式无效");
        }
    }

    private Map<String, Object> deserialize(String detail) {
        if (detail == null || detail.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(detail, DETAIL_TYPE);
        } catch (JsonProcessingException exception) {
            throw new ServiceException(SupportError.INVALID_AUDIT_DETAIL_STORAGE, "存储的审计详情格式无效");
        }
    }

    private NotificationView toNotificationView(SupportNotification notification) {
        return new NotificationView(notification.getId(), notification.getRecipientUserId(), notification.getChannel(),
                notification.getTitle(), notification.getContent(), notification.getStatus(), notification.getSentAt(),
                notification.getReadAt(), notification.getCreatedAt());
    }

    private AuditEventView toAuditEventView(AuditEvent event) {
        return new AuditEventView(event.getId(), event.getRequestId(), event.getActorUserId(), event.getActorName(),
                event.getModuleCode(), event.getActionCode(), event.getTargetType(), event.getTargetId(),
                event.getOutcome(), deserialize(event.getDetail()), event.getOccurredAt());
    }
}
