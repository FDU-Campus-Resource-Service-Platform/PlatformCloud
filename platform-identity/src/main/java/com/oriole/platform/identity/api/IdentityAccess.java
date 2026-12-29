package com.oriole.platform.identity.api;

import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.identity.api.IdentityModels.UserView;

public interface IdentityAccess {

    UserView currentUser(String authorization);

    InternalAuthorizationResponse authorize(String authorization, String permission);

    /** 校验指定在用账号的实际角色授权，派单前须再次检查。 */
    boolean hasExplicitPermission(long userId, String permission);
}
