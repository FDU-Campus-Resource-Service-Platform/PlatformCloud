package com.oriole.platform.common.core.handler;

import com.oriole.platform.common.api.R;
import com.oriole.platform.common.core.constant.CommonError;
import com.oriole.platform.common.core.domain.IResult;
import com.oriole.platform.common.security.exception.PermissionException;
import com.oriole.platform.common.security.exception.PermissionError;
import com.oriole.platform.common.core.exception.ServiceException;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ProblemDetail;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class SpringExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(SpringExceptionHandler.class);

    @ExceptionHandler(ServiceException.class)
    public R<Void> handleServiceException(ServiceException exception) {
        IResult result = exception.getErrorResult();
        log.warn("business exception handled. code={} msgKey={}", result.getCode(), result.getKey());
        return R.fail(result, exception.getMessage());
    }

    @ExceptionHandler(PermissionException.class)
    public R<Void> handlePermissionException(PermissionException exception, HttpServletResponse response) {
        IResult result = exception.getErrorResult();
        response.setStatus(exception.getStatus().value());
        log.warn("permission exception handled. code={} msgKey={}", result.getCode(), result.getKey());
        return R.fail(result, exception.getMessage());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        FieldError fieldError = exception.getBindingResult().getFieldErrors().getFirst();
        IResult error = switch (fieldError.getCode() == null ? "" : fieldError.getCode()) {
            case "NotBlank", "NotNull", "NotEmpty" -> CommonError.REQUEST_PARAM_REQUIRED_MISSING;
            case "Min", "DecimalMin", "Positive", "PositiveOrZero" -> CommonError.REQUEST_PARAM_BELOW_LOWER_BOUND;
            case "Max", "DecimalMax", "Size" -> CommonError.REQUEST_PARAM_ABOVE_UPPER_BOUND;
            default -> CommonError.REQUEST_PARAM_INVALID;
        };
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("uri", request.getDescription(false).replace("uri=", ""));
        detail.put("field", fieldError.getField());
        return new ResponseEntity<>(R.fail(error, fieldError.getDefaultMessage(), detail), headers, status);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        IResult error = status.is4xxClientError() ? CommonError.REQUEST_ERROR : CommonError.INTERNAL_ERROR;
        if (status.is4xxClientError()) {
            log.warn("request exception handled. status={} exception={}", status.value(),
                    exception.getClass().getSimpleName(), exception);
        } else {
            log.error("spring internal error handled. status={} exception={}", status.value(),
                    exception.getClass().getSimpleName(), exception);
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("uri", request.getDescription(false).replace("uri=", ""));
        if (body instanceof ProblemDetail problemDetail) {
            detail.put("title", problemDetail.getTitle());
            detail.put("detail", problemDetail.getDetail());
        }
        return new ResponseEntity<>(R.fail(error, exception.getMessage(), detail), headers, status);
    }

    @ExceptionHandler(Exception.class)
    public R<Map<String, Object>> handleException(Exception exception, HttpServletResponse response) {
        log.error("request failed.", exception);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("class", exception.getClass().getSimpleName());
        return R.fail(CommonError.INTERNAL_ERROR, null, detail);
    }

}
