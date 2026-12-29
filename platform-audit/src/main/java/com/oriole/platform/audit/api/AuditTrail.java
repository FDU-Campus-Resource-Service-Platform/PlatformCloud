package com.oriole.platform.audit.api;

import com.oriole.platform.audit.api.AuditModels.AuditEventRequest;
import com.oriole.platform.audit.api.AuditModels.AuditEventView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;

/** 仅追加操作审计，与调用方参与同一事务。 */
@Validated
public interface AuditTrail {

    AuditEventView recordAuditEvent(@NotNull @Valid AuditEventRequest request);
}
