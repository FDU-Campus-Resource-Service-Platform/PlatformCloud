package com.oriole.platform.identity.service;

import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.identity.api.IdentityAccess;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.identity.api.IdentityModels.UserView;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SessionAccess implements IdentityAccess {
    private final IdentityService identity;

    @Override
    public UserView currentUser(String authorization) {
        return identity.currentUser(bearerToken(authorization));
    }

    @Override
    public InternalAuthorizationResponse authorize(String authorization, String permission) {
        return identity.authorize(bearerToken(authorization), permission);
    }

    @Override
    public boolean hasExplicitPermission(long userId, String permission) {
        return identity.hasExplicitPermission(userId, permission);
    }

    public static String bearerToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ") || authorization.substring(7).isBlank()) {
            throw new PermissionException(PermissionError.NOT_LOGIN);
        }
        return authorization.substring(7).trim();
    }
}
