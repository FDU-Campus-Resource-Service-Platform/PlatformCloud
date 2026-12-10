package com.oriole.platform.identity.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.oriole.platform.common.persistence.AuditedEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("identity_sessions")
public class IdentitySession extends AuditedEntity {
    private Long userId;
    private String tokenHash;
    private LocalDateTime expiresAt;
    private LocalDateTime revokedAt;
}
