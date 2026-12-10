package com.oriole.platform.identity.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.identity.domain.IdentityPermission;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface IdentityPermissionMapper extends BaseMapper<IdentityPermission> {

    @Select("SELECT role_id FROM identity_role_permissions WHERE permission_id = #{permissionId} ORDER BY role_id")
    List<Long> selectRoleIds(long permissionId);

    @Delete("DELETE FROM identity_role_permissions WHERE permission_id = #{permissionId}")
    int deleteRoleAssignments(long permissionId);
}
