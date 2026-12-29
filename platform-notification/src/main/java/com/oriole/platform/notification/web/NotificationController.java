package com.oriole.platform.notification.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.identity.api.IdentityAccess;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.notification.api.NotificationModels.NotificationRequest;
import com.oriole.platform.notification.api.NotificationModels.NotificationView;
import com.oriole.platform.notification.api.NotificationModels.Publication;
import com.oriole.platform.notification.error.NotificationError;
import com.oriole.platform.notification.service.NotificationService;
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
public class NotificationController {

    private final NotificationService notificationService;
    private final String internalToken;
    private final IdentityAccess identityClient;

    public NotificationController(NotificationService notificationService, IdentityAccess identityClient,
            @Value("${support.internal-token:}") String internalToken) {
        this.notificationService = notificationService;
        this.identityClient = identityClient;
        this.internalToken = internalToken;
    }

    @PostMapping("/internal/publications")
    public R<String> publish(@RequestHeader(name = "X-Platform-Internal-Token", required = false) String token,
            @Valid @RequestBody Publication publication) {
        requireInternalToken(token);
        return R.ok(notificationService.publish(publication));
    }

    @PostMapping("/internal/notifications")
    public R<NotificationView> sendNotification(
            @RequestHeader(name = "X-Platform-Internal-Token", required = false) String token,
            @Valid @RequestBody NotificationRequest request) {
        requireInternalToken(token);
        return R.ok(notificationService.sendNotification(request));
    }

    @GetMapping("/users/{userId}/notifications")
    public R<List<NotificationView>> inbox(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId,
            @RequestParam(defaultValue = "1") long page, @RequestParam(defaultValue = "20") long size) {
        InternalAuthorizationResponse user = identity(authorization, "support:notification:read");
        if (user.userId() != userId) {
            throw new ServiceException(NotificationError.NOTIFICATION_OWNERSHIP_REQUIRED);
        }
        validatePage(page, size);
        return R.ok(notificationService.listInbox(userId, page, size));
    }

    @PostMapping("/users/{userId}/notifications/{notificationId}/read")
    public R<NotificationView> markRead(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId, @PathVariable long notificationId) {
        InternalAuthorizationResponse user = identity(authorization, "support:notification:read");
        if (user.userId() != userId) {
            throw new ServiceException(NotificationError.NOTIFICATION_OWNERSHIP_REQUIRED);
        }
        return R.ok(notificationService.markRead(userId, notificationId));
    }

    private void requireInternalToken(String token) {
        if (internalToken.isBlank() || token == null || !java.security.MessageDigest.isEqual(
                internalToken.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                token.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            throw new ServiceException(NotificationError.INTERNAL_TOKEN_INVALID);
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
            throw new ServiceException(NotificationError.INVALID_PAGE);
        }
    }
}
