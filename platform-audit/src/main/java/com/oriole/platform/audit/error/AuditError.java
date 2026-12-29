package com.oriole.platform.audit.error;

import com.oriole.platform.common.core.domain.IBusinessSubject;
import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.common.core.domain.ResultKey;
import com.oriole.platform.common.core.domain.enums.BusinessDomain;
import com.oriole.platform.common.core.exception.ErrorReason;
import java.util.Locale;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum AuditError implements IResult {
    INVALID_AUDIT_DETAIL_STORAGE(6212, AuditSubject.AUDIT_EVENT, ErrorReason.INTERNAL_ERROR, "存储的审计详情格式无效"),
    INVALID_PAGE(6311, AuditSubject.QUERY, ErrorReason.INVALID, "page 必须大于 0，size 必须在 1 到 100 之间"),
    INTERNAL_TOKEN_INVALID(6411, AuditSubject.INTERNAL, ErrorReason.UNAUTHENTICATED, "内部调用令牌无效");

    private final Integer code;
    private final ResultKey key;
    private final String message;

    AuditError(int code, AuditSubject subject, ErrorReason reason, String message) {
        this.code = code;
        this.key = new ResultKey(BusinessDomain.SUPPORT, subject, reason);
        this.message = message;
    }

    @Override public String getMsg() { return message; }

    @RequiredArgsConstructor
    public enum AuditSubject implements IBusinessSubject {
        AUDIT_EVENT, QUERY, INTERNAL;
        @Override public String key() { return name().toLowerCase(Locale.ROOT); }
    }
}
