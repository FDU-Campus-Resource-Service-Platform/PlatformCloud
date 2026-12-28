package com.oriole.platform.identity.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.identity.error.IdentityError;
import com.oriole.platform.identity.api.IdentityModels.CreateUserRequest;
import com.oriole.platform.identity.api.IdentityModels.LoginRequest;
import com.oriole.platform.identity.api.IdentityModels.LoginResponse;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckResponse;
import com.oriole.platform.identity.api.IdentityModels.PermissionRequest;
import com.oriole.platform.identity.api.IdentityModels.RoleRequest;
import com.oriole.platform.identity.api.IdentityModels.RoleView;
import com.oriole.platform.identity.api.IdentityModels.TechnicianOption;
import com.oriole.platform.identity.api.IdentityModels.UpdateUserRequest;
import com.oriole.platform.identity.api.IdentityModels.UserView;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.identity.domain.IdentityPermission;
import com.oriole.platform.identity.domain.IdentityRole;
import com.oriole.platform.identity.domain.IdentitySession;
import com.oriole.platform.identity.domain.IdentityUser;
import com.oriole.platform.identity.repository.IdentityPermissionMapper;
import com.oriole.platform.identity.repository.IdentityRoleMapper;
import com.oriole.platform.identity.repository.IdentitySessionMapper;
import com.oriole.platform.identity.repository.IdentityUserMapper;
import com.oriole.platform.identity.repository.IdentityUserRoleAssignment;
import com.oriole.platform.identity.repository.IdentityRolePermissionAssignment;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdentityService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final IdentityUserMapper userMapper;
    private final IdentityRoleMapper roleMapper;
    private final IdentityPermissionMapper permissionMapper;
    private final IdentitySessionMapper sessionMapper;
    private final PasswordEncoder passwordEncoder;
    private final String bootstrapUsername;
    private final String bootstrapPassword;
    private final String bootstrapToken;
    private final String internalToken;

    public IdentityService(IdentityUserMapper userMapper, IdentityRoleMapper roleMapper,
            IdentityPermissionMapper permissionMapper, IdentitySessionMapper sessionMapper,
            PasswordEncoder passwordEncoder,
            @Value("${identity.bootstrap.username:admin}") String bootstrapUsername,
            @Value("${identity.bootstrap.password:}") String bootstrapPassword,
            @Value("${identity.bootstrap.token:}") String bootstrapToken,
            @Value("${identity.internal-token:}") String internalToken) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.permissionMapper = permissionMapper;
        this.sessionMapper = sessionMapper;
        this.passwordEncoder = passwordEncoder;
        this.bootstrapUsername = bootstrapUsername;
        this.bootstrapPassword = bootstrapPassword;
        this.bootstrapToken = bootstrapToken;
        this.internalToken = internalToken;
    }

    @Transactional
    public UserView bootstrapAdmin(String presentedToken) {
        if (bootstrapPassword.isBlank() || bootstrapToken.isBlank()) {
            throw new ServiceException(IdentityError.BOOTSTRAP_NOT_CONFIGURED);
        }
        requireSecret(IdentityError.BOOTSTRAP_TOKEN_INVALID, bootstrapToken, presentedToken);
        IdentityUser admin = userMapper.selectOne(new QueryWrapper<IdentityUser>().eq("username", bootstrapUsername));
        if (admin == null) {
            admin = new IdentityUser();
            admin.setUsername(bootstrapUsername);
            admin.setPasswordHash(passwordEncoder.encode(bootstrapPassword));
            admin.setDisplayName("系统管理员");
            admin.setStatus("ACTIVE");
            userMapper.insert(admin);
        }
        IdentityRole adminRole = roleMapper.selectOne(new QueryWrapper<IdentityRole>().eq("code", "SYSTEM_ADMIN"));
        if (adminRole == null) {
            adminRole = new IdentityRole();
            adminRole.setCode("SYSTEM_ADMIN");
            adminRole.setName("系统管理员");
            adminRole.setDescription("平台全局管理角色");
            roleMapper.insert(adminRole);
        }
        if (!userMapper.selectRoleIds(admin.getId()).contains(adminRole.getId())) {
            userMapper.insertRole(admin.getId(), adminRole.getId());
        }
        Set<Long> adminPermissionIds = new LinkedHashSet<>(roleMapper.selectPermissionIds(adminRole.getId()));
        for (String[] definition : List.of(
                new String[] {"identity:admin", "身份权限管理"},
                new String[] {"resource:admin", "空间主数据管理"},
                new String[] {"support:notification:read", "通知管理"},
                new String[] {"support:audit:read", "操作审计查询"},
                new String[] {"maintenance:report", "物业故障报修"},
                new String[] {"maintenance:dispatch", "物业工单派单"},
                new String[] {"maintenance:operate", "物业工单维修"},
                new String[] {"maintenance:accept", "物业工单验收"})) {
            IdentityPermission permission = permissionMapper.selectOne(
                    new QueryWrapper<IdentityPermission>().eq("code", definition[0]));
            if (permission == null) {
                permission = new IdentityPermission();
                permission.setCode(definition[0]);
                permission.setName(definition[1]);
                permissionMapper.insert(permission);
            }
            if (!adminPermissionIds.contains(permission.getId())) {
                roleMapper.insertPermission(adminRole.getId(), permission.getId());
                adminPermissionIds.add(permission.getId());
            }
        }
        return toUserView(admin);
    }

    public LoginResponse login(LoginRequest request) {
        IdentityUser user = userMapper.selectOne(new QueryWrapper<IdentityUser>().eq("username", request.username()));
        if (user == null || !"ACTIVE".equals(user.getStatus())
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ServiceException(IdentityError.INVALID_CREDENTIALS);
        }
        byte[] tokenBytes = new byte[32];
        SECURE_RANDOM.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        LocalDateTime expiresAt = LocalDateTime.now().plusHours(12);
        IdentitySession session = new IdentitySession();
        session.setUserId(user.getId());
        session.setTokenHash(sha256(token));
        session.setExpiresAt(expiresAt);
        sessionMapper.insert(session);
        return new LoginResponse(token, expiresAt, toUserView(user));
    }

    @Transactional
    public void logout(String token) {
        IdentitySession session = findActiveSession(token);
        session.setRevokedAt(LocalDateTime.now());
        sessionMapper.updateById(session);
    }

    public UserView currentUser(String token) {
        return toUserView(findActiveUser(token));
    }

    public IdentityUser requireUser(String token) {
        return findActiveUser(token);
    }

    public boolean hasPermission(long userId, String permissionCode) {
        return userMapper.selectPermissionCodes(userId).contains(permissionCode);
    }

    public PermissionCheckResponse checkPermission(long userId, String permissionCode, String presentedToken) {
        requireSecret(PermissionError.NOT_LOGIN, internalToken, presentedToken);
        IdentityUser user = requireUserById(userId);
        if (!"ACTIVE".equals(user.getStatus())) {
            return new PermissionCheckResponse(false);
        }
        return new PermissionCheckResponse(hasPermission(userId, permissionCode));
    }

    public InternalAuthorizationResponse authorize(String bearerToken, String permissionCode) {
        IdentityUser user = findActiveUser(bearerToken);
        Set<String> roles = new LinkedHashSet<>(userMapper.selectRoleCodes(user.getId()));
        Set<String> permissions = new LinkedHashSet<>(userMapper.selectPermissionCodes(user.getId()));
        return new InternalAuthorizationResponse(user.getId(), user.getUsername(), roles, permissions,
                roles.contains("SYSTEM_ADMIN") || permissions.contains(permissionCode));
    }

    public List<TechnicianOption> listTechnicians(long afterId) {
        if (afterId < 0) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        return userMapper.listTechnicians(afterId);
    }

    public List<UserView> listUsers() {
        List<IdentityUser> users = userMapper.selectList(new QueryWrapper<IdentityUser>().orderByAsc("id"));
        if (users.isEmpty()) return List.of();
        List<Long> userIds = users.stream().map(IdentityUser::getId).toList();
        Map<Long, Set<String>> rolesByUser = userMapper.selectRoleAssignments(userIds).stream()
                .collect(Collectors.groupingBy(IdentityUserRoleAssignment::getUserId,
                        Collectors.mapping(IdentityUserRoleAssignment::getRoleCode, Collectors.toCollection(LinkedHashSet::new))));
        return users.stream().map(user -> toUserView(user, rolesByUser.getOrDefault(user.getId(), Set.of()))).toList();
    }

    @Transactional
    public UserView createUser(CreateUserRequest request) {
        if (userMapper.selectCount(new QueryWrapper<IdentityUser>().eq("username", request.username())) > 0) {
            throw new ServiceException(IdentityError.USERNAME_EXISTS);
        }
        IdentityUser user = new IdentityUser();
        user.setUsername(request.username());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setDisplayName(request.displayName());
        user.setEmail(request.email());
        user.setStatus("ACTIVE");
        userMapper.insert(user);
        return toUserView(user);
    }

    public long countUsers() {
        return userMapper.countUsers();
    }

    @Transactional
    public UserView updateUser(long userId, UpdateUserRequest request) {
        IdentityUser user = requireUserById(userId);
        if (!Set.of("ACTIVE", "DISABLED").contains(request.status())) {
            throw new ServiceException(IdentityError.INVALID_USER_STATUS);
        }
        user.setDisplayName(request.displayName());
        user.setEmail(request.email());
        user.setStatus(request.status());
        userMapper.updateById(user);
        if ("DISABLED".equals(request.status())) {
            sessionMapper.revokeByUserId(userId);
        }
        return toUserView(user);
    }

    public List<RoleView> listRoles() {
        List<IdentityRole> roles = roleMapper.selectList(new QueryWrapper<IdentityRole>().orderByAsc("id"));
        if (roles.isEmpty()) return List.of();
        List<Long> roleIds = roles.stream().map(IdentityRole::getId).toList();
        Map<Long, Set<String>> permissionsByRole = roleMapper.selectPermissionAssignments(roleIds).stream()
                .collect(Collectors.groupingBy(IdentityRolePermissionAssignment::getRoleId,
                        Collectors.mapping(IdentityRolePermissionAssignment::getPermissionCode,
                                Collectors.toCollection(LinkedHashSet::new))));
        return roles.stream().map(role -> toRoleView(role,
                permissionsByRole.getOrDefault(role.getId(), Set.of()))).toList();
    }

    @Transactional
    public RoleView createRole(RoleRequest request) {
        if (roleMapper.selectCount(new QueryWrapper<IdentityRole>().eq("code", request.code())) > 0) {
            throw new ServiceException(IdentityError.ROLE_EXISTS);
        }
        IdentityRole role = new IdentityRole();
        role.setCode(request.code());
        role.setName(request.name());
        role.setDescription(request.description());
        roleMapper.insert(role);
        return toRoleView(role);
    }

    @Transactional
    public void deleteRole(long roleId) {
        IdentityRole role = requireRoleById(roleId);
        if ("SYSTEM_ADMIN".equals(role.getCode())) {
            throw new ServiceException(IdentityError.SYSTEM_ROLE_PROTECTED);
        }
        userMapper.selectUserIdsByRole(roleId).forEach(userId -> userMapper.deleteRole(userId, roleId));
        roleMapper.deletePermissions(roleId);
        roleMapper.deleteById(roleId);
    }

    public List<IdentityPermission> listPermissions() {
        return permissionMapper.selectList(new QueryWrapper<IdentityPermission>().orderByAsc("id"));
    }

    public RoleView getRole(long roleId) {
        return toRoleView(requireRoleById(roleId));
    }

    public IdentityPermission getPermission(long permissionId) {
        IdentityPermission permission = permissionMapper.selectById(permissionId);
        if (permission == null) {
            throw new ServiceException(IdentityError.PERMISSION_NOT_FOUND);
        }
        return permission;
    }

    public String username(long userId) {
        return requireUserById(userId).getUsername();
    }

    @Transactional
    public IdentityPermission createPermission(PermissionRequest request) {
        if (permissionMapper.selectCount(new QueryWrapper<IdentityPermission>().eq("code", request.code())) > 0) {
            throw new ServiceException(IdentityError.PERMISSION_EXISTS);
        }
        IdentityPermission permission = new IdentityPermission();
        permission.setCode(request.code());
        permission.setName(request.name());
        permission.setDescription(request.description());
        permissionMapper.insert(permission);
        return permission;
    }

    @Transactional
    public void deletePermission(long permissionId) {
        if (permissionMapper.selectById(permissionId) == null) {
            throw new ServiceException(IdentityError.PERMISSION_NOT_FOUND);
        }
        permissionMapper.deleteRoleAssignments(permissionId);
        permissionMapper.deleteById(permissionId);
    }

    @Transactional
    public void assignRole(long userId, long roleId) {
        requireUserById(userId);
        requireRoleById(roleId);
        if (!userMapper.selectRoleIds(userId).contains(roleId)) {
            userMapper.insertRole(userId, roleId);
        }
    }

    @Transactional
    public void removeRole(long userId, long roleId) {
        requireUserById(userId);
        requireRoleById(roleId);
        userMapper.deleteRole(userId, roleId);
        sessionMapper.revokeByUserId(userId);
    }

    @Transactional
    public void assignPermission(long roleId, long permissionId) {
        requireRoleById(roleId);
        if (permissionMapper.selectById(permissionId) == null) {
            throw new ServiceException(IdentityError.PERMISSION_NOT_FOUND);
        }
        if (!roleMapper.selectPermissionIds(roleId).contains(permissionId)) {
            roleMapper.insertPermission(roleId, permissionId);
        }
    }

    @Transactional
    public void removePermission(long roleId, long permissionId) {
        requireRoleById(roleId);
        roleMapper.deletePermission(roleId, permissionId);
    }

    private IdentityUser findActiveUser(String token) {
        IdentitySession session = findActiveSession(token);
        IdentityUser user = requireUserById(session.getUserId());
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new ServiceException(IdentityError.USER_DISABLED);
        }
        return user;
    }

    private IdentitySession findActiveSession(String token) {
        if (token == null || token.isBlank()) {
            throw new PermissionException(PermissionError.NOT_LOGIN);
        }
        IdentitySession session = sessionMapper.selectByTokenHash(sha256(token));
        if (session == null || session.getRevokedAt() != null || !session.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new ServiceException(IdentityError.SESSION_EXPIRED);
        }
        return session;
    }

    private IdentityUser requireUserById(long userId) {
        IdentityUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new ServiceException(IdentityError.USER_NOT_FOUND);
        }
        return user;
    }

    private IdentityRole requireRoleById(long roleId) {
        IdentityRole role = roleMapper.selectById(roleId);
        if (role == null) {
            throw new ServiceException(IdentityError.ROLE_NOT_FOUND);
        }
        return role;
    }

    private UserView toUserView(IdentityUser user) {
        return toUserView(user, new LinkedHashSet<>(userMapper.selectRoleCodes(user.getId())));
    }

    private UserView toUserView(IdentityUser user, Set<String> roles) {
        return new UserView(user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(),
                user.getStatus(), roles, user.getCreatedAt());
    }

    private RoleView toRoleView(IdentityRole role) {
        return toRoleView(role, new LinkedHashSet<>(roleMapper.selectPermissionCodes(role.getId())));
    }

    private RoleView toRoleView(IdentityRole role, Set<String> permissions) {
        return new RoleView(role.getId(), role.getCode(), role.getName(), role.getDescription(), permissions);
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private void requireSecret(IResult error, String configuredSecret, String presentedSecret) {
        if (configuredSecret.isBlank() || presentedSecret == null
                || !MessageDigest.isEqual(configuredSecret.getBytes(StandardCharsets.UTF_8),
                        presentedSecret.getBytes(StandardCharsets.UTF_8))) {
            throw new ServiceException(error);
        }
    }
}
