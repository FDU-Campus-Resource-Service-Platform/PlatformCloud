package com.oriole.platform.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.oriole.platform.audit.api.AuditTrail;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.notification.api.NotificationModels.NotificationRequest;
import com.oriole.platform.notification.api.NotificationModels.NotificationView;
import com.oriole.platform.notification.api.NotificationModels.Publication;
import com.oriole.platform.notification.api.NotificationPublisher;
import com.oriole.platform.notification.domain.SupportNotification;
import com.oriole.platform.notification.error.NotificationError;
import com.oriole.platform.notification.repository.PublicationMapper;
import com.oriole.platform.notification.repository.SupportNotificationMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationService implements NotificationPublisher {

    private final SupportNotificationMapper notificationMapper;
    private final AuditTrail audit;
    private final ObjectMapper objectMapper;
    private final PublicationMapper publications;

    // 幂等记录、通知、审计共用一个事务。响应丢失时可重放，内容不一致则拒绝。
    @Override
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
            throw new ServiceException(NotificationError.INVALID_AUDIT_DETAIL);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
        publications.ensure(module, requestId, fingerprint);
        var current = publications.lock(module, requestId);
        if (!current.fingerprint().equals(fingerprint)) {
            throw new ServiceException(NotificationError.PUBLICATION_CONFLICT);
        }
        if (current.delivered() == 0) {
            sendNotification(publication.notification());
            audit.recordAuditEvent(publication.audit());
            publications.markDelivered(module, requestId);
        }
        return requestId;
    }

    @Override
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
                throw new ServiceException(NotificationError.NOTIFICATION_NOT_FOUND);
            }
            return toNotificationView(notification);
        }
        return toNotificationView(notificationMapper.selectById(notificationId));
    }

    private NotificationView toNotificationView(SupportNotification notification) {
        return new NotificationView(notification.getId(), notification.getRecipientUserId(), notification.getChannel(),
                notification.getTitle(), notification.getContent(), notification.getStatus(), notification.getSentAt(),
                notification.getReadAt(), notification.getCreatedAt());
    }
}
