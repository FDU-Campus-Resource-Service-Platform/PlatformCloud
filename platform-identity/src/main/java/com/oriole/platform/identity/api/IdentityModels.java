package com.oriole.platform.identity.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.Set;

public final class IdentityModels {

    private IdentityModels() {
    }

    public record LoginRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @Size(max = 128) String password) {
    }

    public record LoginResponse(String accessToken, LocalDateTime expiresAt, UserView user) {
    }

    public record CreateUserRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @Size(min = 8, max = 128) String password,
            @NotBlank @Size(max = 128) String displayName,
            @Email @Size(max = 254) String email) {
    }

    public record UpdateUserRequest(
            @NotBlank @Size(max = 128) String displayName,
            @Email @Size(max = 254) String email,
            @NotBlank String status) {
    }

    public record UserView(Long id, String username, String displayName, String email, String status,
            Set<String> roles, LocalDateTime createdAt) {
    }

    public record RoleRequest(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 128) String name,
            @Size(max = 512) String description) {
    }

    public record PermissionRequest(
            @NotBlank @Size(max = 128) String code,
            @NotBlank @Size(max = 128) String name,
            @Size(max = 512) String description) {
    }

    public record RoleView(Long id, String code, String name, String description, Set<String> permissions) {
    }

    public record OrganizationRequest(@NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 128) String name, @Positive Long parentId) {
    }

    public record OrganizationView(Long id, String code, String name, Long parentId) {
    }

    public record TechnicianOption(long id, String displayName) {
    }

    public record PermissionCheckRequest(long userId, @NotBlank String permission) {
    }

    public record PermissionCheckResponse(boolean allowed) {
    }

    public record InternalAuthorizationResponse(long userId, String username, Set<String> roles,
            Set<String> permissions, boolean permitted) {
    }
}
