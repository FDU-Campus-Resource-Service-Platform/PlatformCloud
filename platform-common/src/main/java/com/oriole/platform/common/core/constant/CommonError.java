package com.oriole.platform.common.core.constant;

import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.common.core.domain.ResultKey;
import com.oriole.platform.common.core.domain.enums.BusinessDomain;
import com.oriole.platform.common.core.exception.ErrorReason;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum CommonError implements IResult {
    INTERNAL_ERROR(1000, new ResultKey(BusinessDomain.FRAMEWORK, CommonSubject.SYSTEM,
            ErrorReason.INTERNAL_ERROR), "系统错误"),
    REQUEST_ERROR(1001, new ResultKey(BusinessDomain.FRAMEWORK, CommonSubject.REQUEST,
            ErrorReason.INTERNAL_ERROR), "请求错误"),
    REQUEST_PARAM_INVALID(1111, new ResultKey(BusinessDomain.FRAMEWORK,
            CommonSubject.REQUEST_PARAMETER_VALIDATOR, ErrorReason.INVALID), "请求参数格式不正确"),
    REQUEST_PARAM_REQUIRED_MISSING(1121, new ResultKey(BusinessDomain.FRAMEWORK,
            CommonSubject.REQUEST_PARAMETER_VALIDATOR, ErrorReason.REQUIRED_MISSING), "必填参数缺失"),
    REQUEST_PARAM_ABOVE_UPPER_BOUND(1131, new ResultKey(BusinessDomain.FRAMEWORK,
            CommonSubject.REQUEST_PARAMETER_VALIDATOR, ErrorReason.ABOVE_UPPER_BOUND), "请求参数超过上限"),
    REQUEST_PARAM_BELOW_LOWER_BOUND(1141, new ResultKey(BusinessDomain.FRAMEWORK,
            CommonSubject.REQUEST_PARAMETER_VALIDATOR, ErrorReason.BELOW_LOWER_BOUND), "请求参数低于下限"),
    SECURITY_CONTEXT_PARAM_MISSING(1311, new ResultKey(BusinessDomain.FRAMEWORK,
            CommonSubject.SECURITY_CONTEXT, ErrorReason.REQUIRED_MISSING), "安全上下文参数错误");

    private final Integer code;
    private final ResultKey key;
    private final String msg;
}
