package com.oriole.platform.common.core.exception;

import com.oriole.platform.common.core.domain.IResult;

public class ServiceException extends RuntimeException {

    private final IResult errorResult;

    public ServiceException(IResult errorResult) {
        super(errorResult.getMsg());
        this.errorResult = errorResult;
    }

    public ServiceException(IResult errorResult, String message) {
        super(message == null ? errorResult.getMsg() : errorResult.getMsg() + ": " + message);
        this.errorResult = errorResult;
    }

    public IResult getErrorResult() {
        return errorResult;
    }
}
