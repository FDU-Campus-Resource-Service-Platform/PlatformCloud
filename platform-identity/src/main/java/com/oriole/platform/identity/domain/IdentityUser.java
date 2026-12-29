package com.oriole.platform.identity.domain;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("identity_users")
public class IdentityUser extends AuditedEntity {
    private String username;
    private String passwordHash;
    private String displayName;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String email;
    private String status;
}
