package com.oriole.platform.resource.api;

/** 操作人为空仅用于一次性校区初始化。 */
public record ResourceChange(Long actorId, String action, String target, long targetId) {
}
