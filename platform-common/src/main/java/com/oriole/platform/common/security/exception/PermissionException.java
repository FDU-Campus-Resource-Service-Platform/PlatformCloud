package com.oriole.platform.common.security.exception;

import com.oriole.platform.common.core.exception.ServiceException;
import org.springframework.http.HttpStatus;

public class PermissionException extends ServiceException {

    public PermissionException(PermissionError error) {
        super(error);
    }

    public PermissionException(PermissionError error, HttpStatus status) {
        super(error);
        this.status = status;
    }

    private HttpStatus status = HttpStatus.UNAUTHORIZED;

    public HttpStatus getStatus() {
        return status;
    }
}
