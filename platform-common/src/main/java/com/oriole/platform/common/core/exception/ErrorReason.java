package com.oriole.platform.common.core.exception;

import com.oriole.platform.common.core.domain.IResultOutcome;
import java.util.Locale;

public enum ErrorReason implements IResultOutcome {
    INVALID(ErrorReasonCategory.BUSINESS),
    REQUIRED_MISSING(ErrorReasonCategory.BUSINESS),
    NOT_FOUND(ErrorReasonCategory.BUSINESS),
    ALREADY_EXISTS(ErrorReasonCategory.BUSINESS),
    CONFLICT(ErrorReasonCategory.BUSINESS),
    STATE_INVALID(ErrorReasonCategory.BUSINESS),
    NOT_ALLOWED(ErrorReasonCategory.BUSINESS),
    UNSUPPORTED(ErrorReasonCategory.BUSINESS),
    EXPIRED(ErrorReasonCategory.BUSINESS),
    LOCKED(ErrorReasonCategory.BUSINESS),
    ABOVE_UPPER_BOUND(ErrorReasonCategory.BUSINESS),
    BELOW_LOWER_BOUND(ErrorReasonCategory.BUSINESS),
    UNAUTHENTICATED(ErrorReasonCategory.SECURITY),
    UNAUTHORIZED(ErrorReasonCategory.SECURITY),
    PERMISSION_DENIED(ErrorReasonCategory.SECURITY),
    EXTERNAL_FAILED(ErrorReasonCategory.EXTERNAL),
    EXTERNAL_TIMEOUT(ErrorReasonCategory.EXTERNAL),
    EXTERNAL_UNAVAILABLE(ErrorReasonCategory.EXTERNAL),
    FAILED(ErrorReasonCategory.SYSTEM),
    TIMEOUT(ErrorReasonCategory.SYSTEM),
    UNAVAILABLE(ErrorReasonCategory.SYSTEM),
    INTERNAL_ERROR(ErrorReasonCategory.SYSTEM);

    public enum ErrorReasonCategory { BUSINESS, SECURITY, SYSTEM, EXTERNAL }

    private final ErrorReasonCategory category;

    ErrorReason(ErrorReasonCategory category) {
        this.category = category;
    }

    public ErrorReasonCategory category() { return category; }

    @Override
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
