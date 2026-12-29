package com.oriole.platform.identity.api;

import java.util.Map;

/** 身份变更只携带操作人、目标和关联记录的编号，避免泄露会话和账号资料。 */
public record IdentityChange(long actorId, String action, String target, long targetId, Map<String, Long> relatedIds) {
    public IdentityChange(long actorId, String action, String target, long targetId) {
        this(actorId, action, target, targetId, Map.of());
    }
}
