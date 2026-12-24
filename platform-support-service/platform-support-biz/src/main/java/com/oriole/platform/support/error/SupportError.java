package com.oriole.platform.support.error;

import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.common.core.domain.IBusinessSubject;
import com.oriole.platform.common.core.domain.ResultKey;
import com.oriole.platform.common.core.domain.enums.BusinessDomain;
import com.oriole.platform.common.core.exception.ErrorReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import java.util.Locale;

@Getter
@RequiredArgsConstructor
public enum SupportError implements IResult {
    PUBLICATION_CONFLICT(6412, SupportSubject.INTERNAL, ErrorReason.CONFLICT, "同一事件的投递内容不一致"),
    NOTIFICATION_NOT_FOUND(6111, SupportSubject.NOTIFICATION, ErrorReason.NOT_FOUND, "通知不存在"),
    INVALID_AUDIT_DETAIL(6211, SupportSubject.AUDIT_EVENT, ErrorReason.INVALID, "审计详情无法序列化"),
    INVALID_AUDIT_DETAIL_STORAGE(6212, SupportSubject.AUDIT_EVENT, ErrorReason.INTERNAL_ERROR, "存储的审计详情格式无效"),
    INVALID_PAGE(6311, SupportSubject.QUERY, ErrorReason.INVALID, "page 必须大于 0，size 必须在 1 到 100 之间"),
    INTERNAL_TOKEN_INVALID(6411, SupportSubject.INTERNAL, ErrorReason.UNAUTHENTICATED, "内部调用令牌无效"),
    NOTIFICATION_OWNERSHIP_REQUIRED(6112, SupportSubject.NOTIFICATION, ErrorReason.PERMISSION_DENIED, "只能读取或更新自己的通知");

    private final Integer code;
    private final ResultKey key;
    private final String message;

    SupportError(int code, SupportSubject subject, ErrorReason reason, String message) {
        this.code = code;
        this.key = new ResultKey(BusinessDomain.SUPPORT, subject, reason);
        this.message = message;
    }

    @Override public String getMsg() { return message; }

    @RequiredArgsConstructor
    public enum SupportSubject implements IBusinessSubject {
        NOTIFICATION, AUDIT_EVENT, QUERY, INTERNAL;
        @Override public String key() { return name().toLowerCase(Locale.ROOT); }
    }
}
