package com.oriole.platform.support.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.support.error.SupportError;
import com.oriole.platform.identity.api.IdentityAuthorizationClient;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.support.api.SupportModels.AuditEventRequest;
import com.oriole.platform.support.api.SupportModels.AuditEventView;
import com.oriole.platform.support.api.SupportModels.NotificationRequest;
import com.oriole.platform.support.api.SupportModels.NotificationView;
import com.oriole.platform.support.api.SupportModels.Publication;
import com.oriole.platform.support.service.SupportService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/support")
public class SupportController {

    private final SupportService supportService;
    private final String internalToken;
    private final IdentityAuthorizationClient identityClient;

    public SupportController(SupportService supportService, IdentityAuthorizationClient identityClient,
            @Value("${support.internal-token:}") String internalToken) {
        this.supportService = supportService;
        this.identityClient = identityClient;
        this.internalToken = internalToken;
    }

    @PostMapping("/internal/publications")
    public R<String> publish(@RequestHeader(name = "X-Platform-Internal-Token", required = false) String token,
            @Valid @RequestBody Publication publication) {
        requireInternalToken(token);
        return R.ok(supportService.publish(publication));
    }

    @PostMapping("/internal/notifications")
    public R<NotificationView> sendNotification(
            @RequestHeader(name = "X-Platform-Internal-Token", required = false) String token,
            @Valid @RequestBody NotificationRequest request) {
        requireInternalToken(token);
        return R.ok(supportService.sendNotification(request));
    }

    @GetMapping("/users/{userId}/notifications")
    public R<List<NotificationView>> inbox(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId,
            @RequestParam(defaultValue = "1") long page, @RequestParam(defaultValue = "20") long size) {
        InternalAuthorizationResponse user = identity(authorization, "support:notification:read");
        if (user.userId() != userId) {
            throw new ServiceException(SupportError.NOTIFICATION_OWNERSHIP_REQUIRED);
        }
        validatePage(page, size);
        return R.ok(supportService.listInbox(userId, page, size));
    }

    @PostMapping("/users/{userId}/notifications/{notificationId}/read")
    public R<NotificationView> markRead(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId, @PathVariable long notificationId) {
        InternalAuthorizationResponse user = identity(authorization, "support:notification:read");
        if (user.userId() != userId) {
            throw new ServiceException(SupportError.NOTIFICATION_OWNERSHIP_REQUIRED);
        }
        return R.ok(supportService.markRead(userId, notificationId));
    }

    @PostMapping("/internal/audit-events")
    public R<AuditEventView> recordAuditEvent(
            @RequestHeader(name = "X-Platform-Internal-Token", required = false) String token,
            @Valid @RequestBody AuditEventRequest request) {
        requireInternalToken(token);
        return R.ok(supportService.recordAuditEvent(request));
    }

    @GetMapping("/audit-events")
    public R<List<AuditEventView>> searchAuditEvents(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(required = false) Long actorUserId, @RequestParam(required = false) String moduleCode,
            @RequestParam(required = false) String actionCode, @RequestParam(required = false) String targetType,
            @RequestParam(required = false) String targetId, @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "50") long size) {
        identity(authorization, "support:audit:read");
        validatePage(page, size);
        return R.ok(supportService.searchAuditEvents(
                actorUserId, moduleCode, actionCode, targetType, targetId, page, size));
    }

    private void requireInternalToken(String token) {
        if (internalToken.isBlank() || token == null || !java.security.MessageDigest.isEqual(
                internalToken.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                token.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            throw new ServiceException(SupportError.INTERNAL_TOKEN_INVALID);
        }
    }

    private InternalAuthorizationResponse identity(String authorization, String permission) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new PermissionException(PermissionError.NOT_LOGIN);
        }
        InternalAuthorizationResponse user = identityClient.authorize(authorization, permission);
        if (user.userId() <= 0 || !user.permitted()) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
        return user;
    }

    private void validatePage(long page, long size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new ServiceException(SupportError.INVALID_PAGE);
        }
    }
}
