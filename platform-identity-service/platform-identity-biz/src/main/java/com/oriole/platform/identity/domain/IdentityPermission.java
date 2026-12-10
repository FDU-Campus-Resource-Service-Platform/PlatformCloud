package com.oriole.platform.identity.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("identity_permissions")
public class IdentityPermission extends AuditedEntity {
    private String code;
    private String name;
    private String description;
}
