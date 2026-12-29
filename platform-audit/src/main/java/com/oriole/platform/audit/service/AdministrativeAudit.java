package com.oriole.platform.audit.service;

import com.oriole.platform.audit.api.AuditModels.AuditEventRequest;
import com.oriole.platform.audit.api.AuditTrail;
import com.oriole.platform.identity.api.IdentityChange;
import com.oriole.platform.resource.api.ResourceChange;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 同步消费，在发起变更的事务内追加审计。只记录编号，禁止传入请求体。 */
@Component
@RequiredArgsConstructor
class AdministrativeAudit {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final AuditTrail audit;

    @EventListener
    public void onIdentityChange(IdentityChange event) {
        audit.recordAuditEvent(new AuditEventRequest(null, event.actorId(), null, "IDENTITY", event.action(),
                event.target(), Long.toString(event.targetId()), "SUCCESS", Map.copyOf(event.relatedIds()),
                LocalDateTime.now(ZONE)));
    }

    @EventListener
    public void onResourceChange(ResourceChange event) {
        audit.recordAuditEvent(new AuditEventRequest(null, event.actorId(), null, "RESOURCE", event.action(),
                event.target(), Long.toString(event.targetId()), "SUCCESS", Map.of(), LocalDateTime.now(ZONE)));
    }
}
