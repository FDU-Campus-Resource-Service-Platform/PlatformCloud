package com.oriole.platform.identity.repository;

import lombok.Data;

@Data
public class IdentityRolePermissionAssignment {
    private Long roleId;
    private String permissionCode;
}
