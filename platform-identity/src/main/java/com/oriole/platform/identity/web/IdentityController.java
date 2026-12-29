package com.oriole.platform.identity.web;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.identity.api.IdentityModels.CreateUserRequest;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.identity.api.IdentityModels.LoginRequest;
import com.oriole.platform.identity.api.IdentityModels.LoginResponse;
import com.oriole.platform.identity.api.IdentityModels.OrganizationRequest;
import com.oriole.platform.identity.api.IdentityModels.OrganizationView;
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
import com.oriole.platform.identity.service.OrganizationService;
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

import static com.oriole.platform.identity.service.SessionAccess.bearerToken;

@Validated
@RestController
@RequestMapping("/api/identity")
public class IdentityController {

    private final IdentityService identityService;

    private final OrganizationService organizations;

    public IdentityController(IdentityService identityService, OrganizationService organizations) {
        this.organizations = organizations;
        this.identityService = identityService;
    }

    @PostMapping("/bootstrap")
    public R<UserView> bootstrap(
            @RequestHeader(name = "X-Bootstrap-Token", required = false) String bootstrapToken) {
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
    public R<List<TechnicianOption>> technicians(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "0") long afterId) {
        if (!identityService.authorize(bearerToken(authorization), "maintenance:dispatch").permitted()) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
        return R.ok(identityService.listTechnicians(afterId));
    }

    @GetMapping("/organizations")
    public R<List<OrganizationView>> organizations(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        requireAdmin(authorization);
        return R.ok(organizations.list());
    }

    @PostMapping("/organizations")
    public R<OrganizationView> createOrganization(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @Valid @RequestBody OrganizationRequest request) {
        return R.ok(organizations.create(requireAdmin(authorization), request));
    }

    @GetMapping("/me/organizations")
    public R<List<OrganizationView>> myOrganizations(
            @RequestHeader(name = "Authorization", required = false) String authorization) {
        return R.ok(organizations.forUser(identityService.currentUser(bearerToken(authorization)).id()));
    }

    @GetMapping("/users/{userId}/organizations")
    public R<List<OrganizationView>> userOrganizations(
            @RequestHeader(name = "Authorization", required = false) String authorization, @PathVariable long userId) {
        requireAdmin(authorization);
        return R.ok(organizations.forUser(userId));
    }

    @PostMapping("/users/{userId}/organizations/{organizationId}")
    public R<Void> addMembership(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId, @PathVariable long organizationId) {
        organizations.add(requireAdmin(authorization), userId, organizationId);
        return R.ok();
    }

    @DeleteMapping("/users/{userId}/organizations/{organizationId}")
    public R<Void> removeMembership(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId, @PathVariable long organizationId) {
        organizations.remove(requireAdmin(authorization), userId, organizationId);
        return R.ok();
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
        return R.ok(identityService.createUser(requireAdmin(authorization), request));
    }

    @PatchMapping("/users/{userId}")
    public R<UserView> updateUser(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId, @Valid @RequestBody UpdateUserRequest request) {
        return R.ok(identityService.updateUser(requireAdmin(authorization), userId, request));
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
        return R.ok(identityService.createRole(requireAdmin(authorization), request));
    }

    @DeleteMapping("/roles/{roleId}")
    public R<Void> deleteRole(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roleId) {
        identityService.deleteRole(requireAdmin(authorization), roleId);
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
        return R.ok(identityService.createPermission(requireAdmin(authorization), request));
    }

    @DeleteMapping("/permissions/{permissionId}")
    public R<Void> deletePermission(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long permissionId) {
        identityService.deletePermission(requireAdmin(authorization), permissionId);
        return R.ok();
    }

    @PostMapping("/users/{userId}/roles/{roleId}")
    public R<Void> assignRole(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId, @PathVariable long roleId) {
        identityService.assignRole(requireAdmin(authorization), userId, roleId);
        return R.ok();
    }

    @DeleteMapping("/users/{userId}/roles/{roleId}")
    public R<Void> removeRole(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long userId, @PathVariable long roleId) {
        identityService.removeRole(requireAdmin(authorization), userId, roleId);
        return R.ok();
    }

    @PostMapping("/roles/{roleId}/permissions/{permissionId}")
    public R<Void> assignPermission(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roleId, @PathVariable long permissionId) {
        identityService.assignPermission(requireAdmin(authorization), roleId, permissionId);
        return R.ok();
    }

    @DeleteMapping("/roles/{roleId}/permissions/{permissionId}")
    public R<Void> removePermission(
            @RequestHeader(name = "Authorization", required = false) String authorization,
            @PathVariable long roleId, @PathVariable long permissionId) {
        identityService.removePermission(requireAdmin(authorization), roleId, permissionId);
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

    private long requireAdmin(String authorization) {
        UserView user = identityService.currentUser(bearerToken(authorization));
        if (!user.roles().contains("SYSTEM_ADMIN")) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED, HttpStatus.FORBIDDEN);
        }
        return user.id();
    }
}
