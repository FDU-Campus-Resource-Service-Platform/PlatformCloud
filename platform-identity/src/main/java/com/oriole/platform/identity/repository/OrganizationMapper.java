package com.oriole.platform.identity.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.identity.domain.IdentityOrganization;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface OrganizationMapper extends BaseMapper<IdentityOrganization> {

    @Select("""
            SELECT o.* FROM identity_organizations o
            JOIN identity_user_organizations m ON m.organization_id = o.id
            WHERE m.user_id = #{userId} ORDER BY o.id
            """)
    List<IdentityOrganization> forUser(long userId);

    @Select("""
            SELECT m.organization_id FROM identity_user_organizations m
            JOIN identity_users u ON u.id = m.user_id
            WHERE m.user_id = #{userId} AND u.status = 'ACTIVE' ORDER BY m.organization_id
            """)
    List<Long> activeOrganizationIds(long userId);

    @Select("""
            SELECT m.user_id FROM identity_user_organizations m
            JOIN identity_users u ON u.id = m.user_id
            WHERE m.user_id = #{userId} AND m.organization_id = #{organizationId} AND u.status = 'ACTIVE'
            FOR UPDATE
            """)
    Long lockActiveMember(long userId, long organizationId);

    @Insert("""
            INSERT INTO identity_user_organizations (user_id, organization_id) VALUES (#{userId}, #{organizationId})
            """)
    void add(long userId, long organizationId);

    @Delete("""
            DELETE FROM identity_user_organizations WHERE user_id = #{userId} AND organization_id = #{organizationId}
            """)
    int remove(long userId, long organizationId);
}
