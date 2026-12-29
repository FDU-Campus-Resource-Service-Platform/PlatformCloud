package com.oriole.platform.identity.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.platform.identity.api.IdentityModels.TechnicianOption;
import com.oriole.platform.identity.domain.IdentityUser;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface IdentityUserMapper extends BaseMapper<IdentityUser> {

    @Select("SELECT r.code FROM identity_roles r JOIN identity_user_roles ur ON ur.role_id = r.id WHERE ur.user_id = #{userId} ORDER BY r.code")
    List<String> selectRoleCodes(long userId);

    @Select({"<script>",
            "SELECT ur.user_id AS userId, r.code AS roleCode FROM identity_user_roles ur",
            "JOIN identity_roles r ON r.id = ur.role_id",
            "WHERE ur.user_id IN",
            "<foreach collection='userIds' item='userId' open='(' separator=',' close=')'>#{userId}</foreach>",
            "ORDER BY ur.user_id, r.code", "</script>"})
    List<IdentityUserRoleAssignment> selectRoleAssignments(@org.apache.ibatis.annotations.Param("userIds") List<Long> userIds);

    @Select("SELECT DISTINCT p.code FROM identity_permissions p JOIN identity_role_permissions rp ON rp.permission_id = p.id JOIN identity_user_roles ur ON ur.role_id = rp.role_id WHERE ur.user_id = #{userId} ORDER BY p.code")
    List<String> selectPermissionCodes(long userId);

    @Select("""
            SELECT u.id, u.display_name FROM identity_users u
            WHERE u.id > #{afterId} AND u.status = 'ACTIVE' AND EXISTS (
                SELECT 1 FROM identity_user_roles ur
                JOIN identity_role_permissions rp ON rp.role_id = ur.role_id
                JOIN identity_permissions p ON p.id = rp.permission_id
                WHERE ur.user_id = u.id AND p.code = 'maintenance:operate'
            ) ORDER BY u.id LIMIT 50
            """)
    List<TechnicianOption> selectTechnicians(long afterId);

    // 并发停用和撤销角色须串行核对，避免两个管理员同时撤掉最后的管理权限。
    @Select("""
            SELECT u.id FROM identity_users u
            JOIN identity_user_roles ur ON ur.user_id = u.id
            JOIN identity_roles r ON r.id = ur.role_id
            WHERE u.status = 'ACTIVE' AND r.code = 'SYSTEM_ADMIN' ORDER BY u.id FOR UPDATE
            """)
    List<Long> lockActiveAdministrators();

    @Select("SELECT * FROM identity_users WHERE id = #{userId} FOR UPDATE")
    IdentityUser lockForSession(long userId);

    @Select("SELECT COUNT(*) FROM identity_users")
    long countUsers();

    @Select("SELECT role_id FROM identity_user_roles WHERE user_id = #{userId} ORDER BY role_id")
    List<Long> selectRoleIds(long userId);

    @Select("SELECT user_id FROM identity_user_roles WHERE role_id = #{roleId} ORDER BY user_id")
    List<Long> selectUserIdsByRole(long roleId);

    @Insert("INSERT INTO identity_user_roles(user_id, role_id) VALUES(#{userId}, #{roleId})")
    int insertRole(long userId, long roleId);

    @Delete("DELETE FROM identity_user_roles WHERE user_id = #{userId} AND role_id = #{roleId}")
    int deleteRole(long userId, long roleId);
}
