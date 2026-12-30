package com.oriole.platform.identity.api;

import com.oriole.platform.identity.api.IdentityModels.OrganizationView;
import java.util.List;

public interface OrganizationDirectory {

    OrganizationView getOrganization(long organizationId);

    /** 返回在用用户的直接归属。上下级关系只用于组织展示。 */
    List<Long> organizationIds(long userId);

    /** 在调用方的写事务内复核并锁定在用账号和指定的直接成员关系。 */
    boolean lockActiveMembership(long userId, long organizationId);
}
