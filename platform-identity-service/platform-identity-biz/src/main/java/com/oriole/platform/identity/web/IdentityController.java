package com.oriole.platform.identity.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.exception.ServiceException;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.identity.error.IdentityError;
import com.oriole.platform.identity.api.IdentityModels.CreateUserRequest;
import com.oriole.platform.identity.api.IdentityModels.LoginRequest;
import com.oriole.platform.identity.api.IdentityModels.LoginResponse;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckRequest;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckResponse;
import com.oriole.platform.identity.api.IdentityModels.PermissionRequest;
import com.oriole.platform.identity.api.IdentityModels.RoleRequest;
import com.oriole.platform.identity.api.IdentityModels.RoleView;
import com.oriole.platform.identity.api.IdentityModels.TechnicianOption;
import com.oriole.platform.identity.api.IdentityModels.UpdateUserRequest;
import com.oriole.platform.identity.api.IdentityModels.UserView;
import com.oriole.platform.identity.domain.IdentityPermission;
import com.oriole.platform.identity.service.IdentityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/identity")
public class IdentityController {

    private final IdentityService identityService;

    public IdentityController(IdentityService identityService) {
        this.identityService = identityService;
    }

    @PostMapping("/bootstrap")
    public R<UserView> bootstrap(
            @RequestHeader(name = "X-Bootstrap-Token", required = false) String bootstrapToken) {
        if (identityService.countUsers() > 0) {
            throw new ServiceException(IdentityError.BOOTSTRAP_ALREADY_COMPLETED);
        }
        return R.ok(identityService.bootstrapAdmin(bootstrapToken));
    }

    @PostMapping("/login")
    public R<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return R.ok(identityService.login(request));
    }

    @PostMapping("/logout")
    public R<Void> logout(@RequestHeader(name = "Authorization", required = false) String authorization) {
        identityService.logout(bearerToken(authorization));
        return R.ok();
    }

    @GetMapping("/me")
    public R<UserView> currentUser(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        return R.ok(identityService.currentUser(bearerToken(authorization)));
    }

    @GetMapping("/maintenance-technicians")
    @Tag(name = "物业报修工单")
    @Operation(summary = "查询可指派维修人员", description = """
            - 用途：为派单和改派提供维修人员选项。
            - 请求：afterId 为上一批最后一个用户 ID，首次可不传。
            - 约束：须有 maintenance:dispatch 权限，候选人必须在用且持有 maintenance:operate。
            - 处理：按用户 ID 升序返回最多 50 人，不提供完整账号资料；派单时再次校验。
            - 失败：无派单权限 -> PermissionError.PERMISSION_DENIED；游标为负 -> CommonError.REQUEST_PARAM_INVALID。
            - 响应：每项仅包含用户 ID 和显示名称。
            """)
    public R<List<TechnicianOption>> technicians(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "0") long afterId) {
        if (!identityService.authorize(bearerToken(authorization), "maintenance:dispatch").permitted()) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
        return R.ok(identityService.listTechnicians(afterId));
    }

    @GetMapping("/users")
    public R<List<UserView>> listUsers(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        requireAdmin(authorization);
        return R.ok(identityService.listUsers());
    }

    @PostMapping("/users")
    public R<UserView> createUser(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody CreateUserRequest request) {
        requireAdmin(authorization);
        return R.ok(identityService.createUser(request));
    }

    @PatchMapping("/users/{userId}")
    public R<UserView> updateUser(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId, @Valid @RequestBody UpdateUserRequest request) {
        requireAdmin(authorization);
        return R.ok(identityService.updateUser(userId, request));
    }

    @GetMapping("/roles")
    public R<List<RoleView>> listRoles(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        requireAdmin(authorization);
        return R.ok(identityService.listRoles());
    }

    @PostMapping("/roles")
    public R<RoleView> createRole(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody RoleRequest request) {
        requireAdmin(authorization);
        return R.ok(identityService.createRole(request));
    }

    @DeleteMapping("/roles/{roleId}")
    public R<Void> deleteRole(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roleId) {
        requireAdmin(authorization);
        identityService.deleteRole(roleId);
        return R.ok();
    }

    @GetMapping("/permissions")
    public R<List<IdentityPermission>> listPermissions(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        requireAdmin(authorization);
        return R.ok(identityService.listPermissions());
    }

    @PostMapping("/permissions")
    public R<IdentityPermission> createPermission(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody PermissionRequest request) {
        requireAdmin(authorization);
        return R.ok(identityService.createPermission(request));
    }

    @DeleteMapping("/permissions/{permissionId}")
    public R<Void> deletePermission(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long permissionId) {
        requireAdmin(authorization);
        identityService.deletePermission(permissionId);
        return R.ok();
    }

    @PostMapping("/users/{userId}/roles/{roleId}")
    public R<Void> assignRole(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId, @PathVariable long roleId) {
        requireAdmin(authorization);
        identityService.assignRole(userId, roleId);
        return R.ok();
    }

    @DeleteMapping("/users/{userId}/roles/{roleId}")
    public R<Void> removeRole(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId, @PathVariable long roleId) {
        requireAdmin(authorization);
        identityService.removeRole(userId, roleId);
        return R.ok();
    }

    @PostMapping("/roles/{roleId}/permissions/{permissionId}")
    public R<Void> assignPermission(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roleId, @PathVariable long permissionId) {
        requireAdmin(authorization);
        identityService.assignPermission(roleId, permissionId);
        return R.ok();
    }

    @DeleteMapping("/roles/{roleId}/permissions/{permissionId}")
    public R<Void> removePermission(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roleId, @PathVariable long permissionId) {
        requireAdmin(authorization);
        identityService.removePermission(roleId, permissionId);
        return R.ok();
    }

    @PostMapping("/permissions/check")
    public R<PermissionCheckResponse> checkPermission(
            @RequestHeader(name = "X-Identity-Internal-Token", required = false) String internalToken,
            @Valid @RequestBody PermissionCheckRequest request) {
        return R.ok(identityService.checkPermission(
                request.userId(), request.permission(), internalToken));
    }

    @GetMapping("/internal/authorize")
    public InternalAuthorizationResponse authorize(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam String permission) {
        return identityService.authorize(bearerToken(authorization), permission);
    }

    private void requireAdmin(String authorization) {
        UserView user = identityService.currentUser(bearerToken(authorization));
        if (!user.roles().contains("SYSTEM_ADMIN")) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
    }

    private String bearerToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new PermissionException(PermissionError.NOT_LOGIN);
        }
        return authorization.substring("Bearer ".length()).trim();
    }
}
