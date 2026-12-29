package com.oriole.platform.identity.api;

import com.oriole.platform.identity.api.IdentityModels.OrganizationView;
import java.util.List;

public interface OrganizationDirectory {

    OrganizationView getOrganization(long organizationId);

    /** 返回在用用户的直接归属。上下级关系只用于组织展示。 */
    List<Long> organizationIds(long userId);
}
