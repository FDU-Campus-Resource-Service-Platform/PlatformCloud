package com.oriole.platform.audit.web;

import com.oriole.platform.audit.api.AuditModels.AuditEventRequest;
import com.oriole.platform.audit.api.AuditModels.AuditEventView;
import com.oriole.platform.audit.error.AuditError;
import com.oriole.platform.audit.service.AuditService;
import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.identity.api.IdentityAccess;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/support")
public class AuditController {

    private final AuditService auditService;
    private final String internalToken;
    private final IdentityAccess identityClient;

    public AuditController(AuditService auditService, IdentityAccess identityClient,
            @Value("${support.internal-token:}") String internalToken) {
        this.auditService = auditService;
        this.identityClient = identityClient;
        this.internalToken = internalToken;
    }

    @PostMapping("/internal/audit-events")
    public R<AuditEventView> recordAuditEvent(
            @RequestHeader(name = "X-Platform-Internal-Token", required = false) String token,
            @Valid @RequestBody AuditEventRequest request) {
        requireInternalToken(token);
        return R.ok(auditService.recordAuditEvent(request));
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
        return R.ok(auditService.searchAuditEvents(
                actorUserId, moduleCode, actionCode, targetType, targetId, page, size));
    }

    private void requireInternalToken(String token) {
        if (internalToken.isBlank() || token == null || !java.security.MessageDigest.isEqual(
                internalToken.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                token.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            throw new ServiceException(AuditError.INTERNAL_TOKEN_INVALID);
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
            throw new ServiceException(AuditError.INVALID_PAGE);
        }
    }
}
