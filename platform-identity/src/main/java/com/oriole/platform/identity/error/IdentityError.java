package com.oriole.platform.identity.error;

import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.common.core.domain.ResultKey;
import com.oriole.platform.common.core.domain.enums.BusinessDomain;
import com.oriole.platform.common.core.exception.ErrorReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum IdentityError implements IResult {
    BOOTSTRAP_ALREADY_COMPLETED(2111, IdentitySubject.BOOTSTRAP, ErrorReason.ALREADY_EXISTS, "管理员初始化只能执行一次"),
    BOOTSTRAP_NOT_CONFIGURED(2112, IdentitySubject.BOOTSTRAP, ErrorReason.UNAVAILABLE, "初始管理员凭证未配置"),
    BOOTSTRAP_TOKEN_INVALID(2113, IdentitySubject.AUTH, ErrorReason.UNAUTHENTICATED, "管理员初始化令牌无效"),
    INVALID_CREDENTIALS(2121, IdentitySubject.AUTH, ErrorReason.INVALID, "用户名或密码不正确"),
    USERNAME_EXISTS(2211, IdentitySubject.USER, ErrorReason.ALREADY_EXISTS, "用户名已存在"),
    INVALID_USER_STATUS(2212, IdentitySubject.USER, ErrorReason.INVALID, "用户状态只能是 ACTIVE 或 DISABLED"),
    USER_DISABLED(2213, IdentitySubject.USER, ErrorReason.LOCKED, "用户已停用"),
    USER_NOT_FOUND(2214, IdentitySubject.USER, ErrorReason.NOT_FOUND, "用户不存在"),
    EMAIL_EXISTS(2215, IdentitySubject.USER, ErrorReason.ALREADY_EXISTS, "邮箱已被使用"),
    SESSION_EXPIRED(2122, IdentitySubject.AUTH, ErrorReason.EXPIRED, "登录状态已失效，请重新登录"),
    ROLE_EXISTS(2311, IdentitySubject.ROLE, ErrorReason.ALREADY_EXISTS, "角色编码已存在"),
    ROLE_NOT_FOUND(2312, IdentitySubject.ROLE, ErrorReason.NOT_FOUND, "角色不存在"),
    SYSTEM_ROLE_PROTECTED(2313, IdentitySubject.ROLE, ErrorReason.NOT_ALLOWED, "系统管理员角色不能删除"),
    LAST_ADMIN_REQUIRED(2314, IdentitySubject.ROLE, ErrorReason.NOT_ALLOWED, "必须保留一名在用的系统管理员"),
    PERMISSION_NOT_FOUND(2411, IdentitySubject.PERMISSION, ErrorReason.NOT_FOUND, "权限不存在"),
    PERMISSION_EXISTS(2412, IdentitySubject.PERMISSION, ErrorReason.ALREADY_EXISTS, "权限编码已存在"),
    ORGANIZATION_EXISTS(2511, IdentitySubject.ORGANIZATION, ErrorReason.ALREADY_EXISTS, "组织编码已存在"),
    ORGANIZATION_NOT_FOUND(2512, IdentitySubject.ORGANIZATION, ErrorReason.NOT_FOUND, "组织不存在");

    private final Integer code;
    private final ResultKey key;
    private final String message;

    IdentityError(int code, IdentitySubject subject, ErrorReason reason, String message) {
        this.code = code;
        this.key = new ResultKey(BusinessDomain.IDENTITY, subject, reason);
        this.message = message;
    }

    @Override
    public String getMsg() { return message; }

    @RequiredArgsConstructor
    public enum IdentitySubject implements com.oriole.platform.common.core.domain.IBusinessSubject {
        BOOTSTRAP("bootstrap"), AUTH("auth"), USER("user"), ROLE("role"), PERMISSION("permission"),
        ORGANIZATION("organization");
        private final String key;
        @Override public String key() { return key; }
    }
}
