package com.oriole.platform.identity.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.identity.domain.IdentityRole;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface IdentityRoleMapper extends BaseMapper<IdentityRole> {

    @Select("SELECT p.code FROM identity_permissions p JOIN identity_role_permissions rp ON rp.permission_id = p.id WHERE rp.role_id = #{roleId} ORDER BY p.code")
    List<String> selectPermissionCodes(long roleId);

    @Select({"<script>",
            "SELECT rp.role_id AS roleId, p.code AS permissionCode FROM identity_role_permissions rp",
            "JOIN identity_permissions p ON p.id = rp.permission_id",
            "WHERE rp.role_id IN",
            "<foreach collection='roleIds' item='roleId' open='(' separator=',' close=')'>#{roleId}</foreach>",
            "ORDER BY rp.role_id, p.code", "</script>"})
    List<IdentityRolePermissionAssignment> selectPermissionAssignments(
            @org.apache.ibatis.annotations.Param("roleIds") List<Long> roleIds);

    @Select("SELECT user_id FROM identity_user_roles WHERE role_id = #{roleId} ORDER BY user_id")
    List<Long> selectUserIds(long roleId);

    @Select("SELECT permission_id FROM identity_role_permissions WHERE role_id = #{roleId} ORDER BY permission_id")
    List<Long> selectPermissionIds(long roleId);

    @Delete("DELETE FROM identity_role_permissions WHERE role_id = #{roleId}")
    int deletePermissions(long roleId);

    @Insert("INSERT INTO identity_role_permissions(role_id, permission_id) VALUES(#{roleId}, #{permissionId})")
    int insertPermission(long roleId, long permissionId);

    @Delete("DELETE FROM identity_role_permissions WHERE role_id = #{roleId} AND permission_id = #{permissionId}")
    int deletePermission(long roleId, long permissionId);
}
