package com.oriole.platform.identity.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.identity.api.IdentityChange;
import com.oriole.platform.identity.api.IdentityModels.OrganizationRequest;
import com.oriole.platform.identity.api.IdentityModels.OrganizationView;
import com.oriole.platform.identity.api.OrganizationDirectory;
import com.oriole.platform.identity.domain.IdentityOrganization;
import com.oriole.platform.identity.error.IdentityError;
import com.oriole.platform.identity.repository.IdentityUserMapper;
import com.oriole.platform.identity.repository.OrganizationMapper;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrganizationService implements OrganizationDirectory {

    private final OrganizationMapper organizations;
    private final IdentityUserMapper users;
    private final ApplicationEventPublisher events;

    @Override
    public OrganizationView getOrganization(long organizationId) {
        var organization = organizations.selectById(organizationId);
        if (organization == null) {
            throw new ServiceException(IdentityError.ORGANIZATION_NOT_FOUND);
        }
        return view(organization);
    }

    @Override
    public List<Long> organizationIds(long userId) {
        return organizations.activeOrganizationIds(userId);
    }

    @Override
    public boolean lockActiveMembership(long userId, long organizationId) {
        return organizations.lockActiveMember(userId, organizationId) != null;
    }

    public List<OrganizationView> list() {
        return organizations.selectList(new QueryWrapper<IdentityOrganization>().orderByAsc("id"))
                .stream().map(this::view).toList();
    }

    public List<OrganizationView> forUser(long userId) {
        requireUser(userId);
        return organizations.forUser(userId).stream().map(this::view).toList();
    }

    @Transactional
    public OrganizationView create(long actorId, OrganizationRequest request) {
        if (request.parentId() != null) {
            getOrganization(request.parentId());
        }
        var organization = new IdentityOrganization();
        organization.setCode(request.code().strip());
        organization.setName(request.name().strip());
        organization.setParentId(request.parentId());
        try {
            organizations.insert(organization);
        } catch (DuplicateKeyException duplicate) {
            throw new ServiceException(IdentityError.ORGANIZATION_EXISTS);
        }
        events.publishEvent(new IdentityChange(actorId, "ORGANIZATION_CREATED", "ORGANIZATION", organization.getId()));
        return view(organization);
    }

    @Transactional
    public void add(long actorId, long userId, long organizationId) {
        requireUser(userId);
        getOrganization(organizationId);
        try {
            organizations.add(userId, organizationId);
        } catch (DuplicateKeyException alreadyAssigned) {
            return;
        }
        events.publishEvent(new IdentityChange(actorId, "MEMBERSHIP_ADDED", "USER", userId,
                Map.of("organizationId", organizationId)));
    }

    @Transactional
    public void remove(long actorId, long userId, long organizationId) {
        requireUser(userId);
        getOrganization(organizationId);
        if (organizations.remove(userId, organizationId) > 0) {
            events.publishEvent(new IdentityChange(actorId, "MEMBERSHIP_REMOVED", "USER", userId,
                    Map.of("organizationId", organizationId)));
        }
    }

    private void requireUser(long userId) {
        if (users.selectById(userId) == null) {
            throw new ServiceException(IdentityError.USER_NOT_FOUND);
        }
    }

    private OrganizationView view(IdentityOrganization organization) {
        return new OrganizationView(organization.getId(), organization.getCode(), organization.getName(),
                organization.getParentId());
    }
}
