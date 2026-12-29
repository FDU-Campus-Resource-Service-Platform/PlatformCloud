package com.oriole.platform.identity.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.identity.api.IdentityChange;
import com.oriole.platform.identity.api.IdentityModels.CreateUserRequest;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.identity.api.IdentityModels.LoginRequest;
import com.oriole.platform.identity.api.IdentityModels.LoginResponse;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckResponse;
import com.oriole.platform.identity.api.IdentityModels.PermissionRequest;
import com.oriole.platform.identity.api.IdentityModels.RoleRequest;
import com.oriole.platform.identity.api.IdentityModels.RoleView;
import com.oriole.platform.identity.api.IdentityModels.TechnicianOption;
import com.oriole.platform.identity.api.IdentityModels.UpdateUserRequest;
import com.oriole.platform.identity.api.IdentityModels.UserView;
import com.oriole.platform.identity.domain.IdentityPermission;
import com.oriole.platform.identity.domain.IdentityRole;
import com.oriole.platform.identity.domain.IdentitySession;
import com.oriole.platform.identity.domain.IdentityUser;
import com.oriole.platform.identity.error.IdentityError;
import com.oriole.platform.identity.repository.IdentityPermissionMapper;
import com.oriole.platform.identity.repository.IdentityRoleMapper;
import com.oriole.platform.identity.repository.IdentityRolePermissionAssignment;
import com.oriole.platform.identity.repository.IdentitySessionMapper;
import com.oriole.platform.identity.repository.IdentityUserMapper;
import com.oriole.platform.identity.repository.IdentityUserRoleAssignment;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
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
    private final ApplicationEventPublisher events;
    private final String bootstrapUsername;
    private final String bootstrapPassword;
    private final String bootstrapToken;
    private final String internalToken;

    public IdentityService(IdentityUserMapper userMapper, IdentityRoleMapper roleMapper,
            IdentityPermissionMapper permissionMapper, IdentitySessionMapper sessionMapper,
            PasswordEncoder passwordEncoder, ApplicationEventPublisher events,
            @Value("${identity.bootstrap.username:admin}") String bootstrapUsername,
            @Value("${identity.bootstrap.password:}") String bootstrapPassword,
            @Value("${identity.bootstrap.token:}") String bootstrapToken,
            @Value("${identity.internal-token:}") String internalToken) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.permissionMapper = permissionMapper;
        this.sessionMapper = sessionMapper;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
        this.bootstrapUsername = bootstrapUsername;
        this.bootstrapPassword = bootstrapPassword;
        this.bootstrapToken = bootstrapToken;
        this.internalToken = internalToken;
    }

    @Transactional
    public UserView bootstrapAdmin(String presentedToken) {
        if (userMapper.countUsers() > 0) {
            throw new ServiceException(IdentityError.BOOTSTRAP_ALREADY_COMPLETED);
        }
        if (bootstrapPassword.isBlank() || bootstrapToken.isBlank()) {
            throw new ServiceException(IdentityError.BOOTSTRAP_NOT_CONFIGURED);
        }
        requireSecret(IdentityError.BOOTSTRAP_TOKEN_INVALID, bootstrapToken, presentedToken);
        var admin = new IdentityUser();
        admin.setUsername(bootstrapUsername);
        admin.setPasswordHash(passwordEncoder.encode(bootstrapPassword));
        admin.setDisplayName("系统管理员");
        admin.setStatus("ACTIVE");
        var adminRole = new IdentityRole();
        adminRole.setCode("SYSTEM_ADMIN");
        adminRole.setName("系统管理员");
        adminRole.setDescription("平台全局管理角色");
        // 并发请求可能同时看见空库，账号和系统角色的唯一键决定哪一次初始化提交。
        try {
            userMapper.insert(admin);
            roleMapper.insert(adminRole);
        } catch (DuplicateKeyException alreadyInitialized) {
            throw new ServiceException(IdentityError.BOOTSTRAP_ALREADY_COMPLETED);
        }
        userMapper.insertRole(admin.getId(), adminRole.getId());
        for (String[] definition : List.of(
                new String[] {"identity:admin", "身份权限管理"},
                new String[] {"resource:admin", "空间主数据管理"},
                new String[] {"support:notification:read", "通知管理"},
                new String[] {"support:audit:read", "操作审计查询"})) {
            IdentityPermission permission = permissionMapper.selectOne(
                    new QueryWrapper<IdentityPermission>().eq("code", definition[0]));
            if (permission == null) {
                permission = new IdentityPermission();
                permission.setCode(definition[0]);
                permission.setName(definition[1]);
                permissionMapper.insert(permission);
            }
            roleMapper.insertPermission(adminRole.getId(), permission.getId());
        }
        events.publishEvent(new IdentityChange(admin.getId(), "ADMIN_INITIALIZED", "USER", admin.getId()));
        return toUserView(admin);
    }

    @Transactional
    public LoginResponse login(LoginRequest request) {
        IdentityUser user = userMapper.selectOne(new QueryWrapper<IdentityUser>().eq("username", request.username()));
        if (user == null || !"ACTIVE".equals(user.getStatus())
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ServiceException(IdentityError.INVALID_CREDENTIALS);
        }
        // 密码验证较慢。签发前再锁定并复核，停用和会话写入必须按同一用户串行完成。
        IdentityUser locked = userMapper.lockForSession(user.getId());
        if (locked == null || !"ACTIVE".equals(locked.getStatus())
                || !locked.getPasswordHash().equals(user.getPasswordHash())) {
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
        events.publishEvent(new IdentityChange(user.getId(), "LOGIN", "USER", user.getId()));
        return new LoginResponse(token, expiresAt, toUserView(locked));
    }

    @Transactional
    public void logout(String token) {
        IdentitySession session = findActiveSession(token);
        session.setRevokedAt(LocalDateTime.now());
        sessionMapper.updateById(session);
        events.publishEvent(new IdentityChange(session.getUserId(), "LOGOUT", "USER", session.getUserId()));
    }

    public UserView currentUser(String token) {
        return toUserView(findActiveUser(token));
    }

    public boolean hasExplicitPermission(long userId, String permissionCode) {
        IdentityUser user = requireUserById(userId);
        return "ACTIVE".equals(user.getStatus()) && userMapper.selectPermissionCodes(userId).contains(permissionCode);
    }

    public List<TechnicianOption> listTechnicians(long afterId) {
        if (afterId < 0) {
            throw new ServiceException(CommonError.REQUEST_PARAM_INVALID);
        }
        return userMapper.selectTechnicians(afterId);
    }

    public PermissionCheckResponse checkPermission(long userId, String permissionCode, String presentedToken) {
        requireSecret(PermissionError.NOT_LOGIN, internalToken, presentedToken);
        return new PermissionCheckResponse(hasExplicitPermission(userId, permissionCode));
    }

    public InternalAuthorizationResponse authorize(String bearerToken, String permissionCode) {
        IdentityUser user = findActiveUser(bearerToken);
        Set<String> roles = new LinkedHashSet<>(userMapper.selectRoleCodes(user.getId()));
        Set<String> permissions = new LinkedHashSet<>(userMapper.selectPermissionCodes(user.getId()));
        return new InternalAuthorizationResponse(user.getId(), user.getUsername(), roles, permissions,
                roles.contains("SYSTEM_ADMIN") || permissions.contains(permissionCode));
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
    public UserView createUser(long actorId, CreateUserRequest request) {
        if (userMapper.selectCount(new QueryWrapper<IdentityUser>().eq("username", request.username())) > 0) {
            throw new ServiceException(IdentityError.USERNAME_EXISTS);
        }
        String email = availableEmail(request.email(), null);
        IdentityUser user = new IdentityUser();
        user.setUsername(request.username());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setDisplayName(request.displayName());
        user.setEmail(email);
        user.setStatus("ACTIVE");
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException duplicate) {
            // 并发写入时由唯一键兜底，锁定读区分用户名和邮箱冲突。
            boolean usernameTaken = userMapper.selectOne(new QueryWrapper<IdentityUser>()
                    .eq("username", request.username()).last("FOR UPDATE")) != null;
            throw new ServiceException(usernameTaken ? IdentityError.USERNAME_EXISTS : IdentityError.EMAIL_EXISTS);
        }
        events.publishEvent(new IdentityChange(actorId, "USER_CREATED", "USER", user.getId()));
        return toUserView(user);
    }

    @Transactional
    public UserView updateUser(long actorId, long userId, UpdateUserRequest request) {
        IdentityUser user = requireUserById(userId);
        if (!Set.of("ACTIVE", "DISABLED").contains(request.status())) {
            throw new ServiceException(IdentityError.INVALID_USER_STATUS);
        }
        if ("DISABLED".equals(request.status())) {
            keepAdministrator(userId);
        }
        user.setDisplayName(request.displayName());
        if (request.email() != null) {
            user.setEmail(availableEmail(request.email(), userId));
        }
        user.setStatus(request.status());
        try {
            userMapper.updateById(user);
        } catch (DuplicateKeyException duplicate) {
            throw new ServiceException(IdentityError.EMAIL_EXISTS);
        }
        events.publishEvent(new IdentityChange(actorId, "USER_UPDATED", "USER", userId));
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
    public RoleView createRole(long actorId, RoleRequest request) {
        if (roleMapper.selectCount(new QueryWrapper<IdentityRole>().eq("code", request.code())) > 0) {
            throw new ServiceException(IdentityError.ROLE_EXISTS);
        }
        IdentityRole role = new IdentityRole();
        role.setCode(request.code());
        role.setName(request.name());
        role.setDescription(request.description());
        roleMapper.insert(role);
        events.publishEvent(new IdentityChange(actorId, "ROLE_CREATED", "ROLE", role.getId()));
        return toRoleView(role);
    }

    @Transactional
    public void deleteRole(long actorId, long roleId) {
        IdentityRole role = requireRoleById(roleId);
        if ("SYSTEM_ADMIN".equals(role.getCode())) {
            throw new ServiceException(IdentityError.SYSTEM_ROLE_PROTECTED);
        }
        userMapper.selectUserIdsByRole(roleId).forEach(userId -> userMapper.deleteRole(userId, roleId));
        roleMapper.deletePermissions(roleId);
        roleMapper.deleteById(roleId);
        events.publishEvent(new IdentityChange(actorId, "ROLE_DELETED", "ROLE", roleId));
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
    public IdentityPermission createPermission(long actorId, PermissionRequest request) {
        if (permissionMapper.selectCount(new QueryWrapper<IdentityPermission>().eq("code", request.code())) > 0) {
            throw new ServiceException(IdentityError.PERMISSION_EXISTS);
        }
        IdentityPermission permission = new IdentityPermission();
        permission.setCode(request.code());
        permission.setName(request.name());
        permission.setDescription(request.description());
        permissionMapper.insert(permission);
        events.publishEvent(new IdentityChange(actorId, "PERMISSION_CREATED", "PERMISSION", permission.getId()));
        return permission;
    }

    @Transactional
    public void deletePermission(long actorId, long permissionId) {
        if (permissionMapper.selectById(permissionId) == null) {
            throw new ServiceException(IdentityError.PERMISSION_NOT_FOUND);
        }
        permissionMapper.deleteRoleAssignments(permissionId);
        permissionMapper.deleteById(permissionId);
        events.publishEvent(new IdentityChange(actorId, "PERMISSION_DELETED", "PERMISSION", permissionId));
    }

    @Transactional
    public void assignRole(long actorId, long userId, long roleId) {
        requireUserById(userId);
        requireRoleById(roleId);
        if (!userMapper.selectRoleIds(userId).contains(roleId)) {
            userMapper.insertRole(userId, roleId);
            events.publishEvent(new IdentityChange(actorId, "ROLE_ASSIGNED", "USER", userId, Map.of("roleId", roleId)));
        }
    }

    @Transactional
    public void removeRole(long actorId, long userId, long roleId) {
        requireUserById(userId);
        IdentityRole role = requireRoleById(roleId);
        if ("SYSTEM_ADMIN".equals(role.getCode())) {
            keepAdministrator(userId);
        }
        if (userMapper.deleteRole(userId, roleId) > 0) {
            sessionMapper.revokeByUserId(userId);
            events.publishEvent(new IdentityChange(actorId, "ROLE_REMOVED", "USER", userId, Map.of("roleId", roleId)));
        }
    }

    @Transactional
    public void assignPermission(long actorId, long roleId, long permissionId) {
        requireRoleById(roleId);
        if (permissionMapper.selectById(permissionId) == null) {
            throw new ServiceException(IdentityError.PERMISSION_NOT_FOUND);
        }
        if (!roleMapper.selectPermissionIds(roleId).contains(permissionId)) {
            roleMapper.insertPermission(roleId, permissionId);
            events.publishEvent(new IdentityChange(actorId, "PERMISSION_ASSIGNED", "ROLE", roleId,
                    Map.of("permissionId", permissionId)));
        }
    }

    @Transactional
    public void removePermission(long actorId, long roleId, long permissionId) {
        requireRoleById(roleId);
        if (roleMapper.deletePermission(roleId, permissionId) > 0) {
            events.publishEvent(new IdentityChange(actorId, "PERMISSION_REMOVED", "ROLE", roleId,
                    Map.of("permissionId", permissionId)));
        }
    }

    private String availableEmail(String email, Long currentId) {
        if (email == null || email.isBlank()) {
            return null;
        }
        if (userMapper.selectCount(new QueryWrapper<IdentityUser>().eq("email", email)
                .ne(currentId != null, "id", currentId)) > 0) {
            throw new ServiceException(IdentityError.EMAIL_EXISTS);
        }
        return email;
    }

    private void keepAdministrator(long userId) {
        List<Long> admins = userMapper.lockActiveAdministrators();
        if (admins.size() == 1 && admins.getFirst() == userId) {
            throw new ServiceException(IdentityError.LAST_ADMIN_REQUIRED);
        }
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
