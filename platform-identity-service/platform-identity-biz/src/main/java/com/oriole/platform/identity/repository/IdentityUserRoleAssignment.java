package com.oriole.platform.identity.repository;

import lombok.Data;

@Data
public class IdentityUserRoleAssignment {
    private Long userId;
    private String roleCode;
}
