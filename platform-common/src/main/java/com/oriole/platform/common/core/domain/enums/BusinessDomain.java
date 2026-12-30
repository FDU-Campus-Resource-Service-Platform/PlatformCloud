package com.oriole.platform.common.core.domain.enums;

import java.util.Locale;

public enum BusinessDomain {
    FRAMEWORK,
    USER,
    SYSTEM,
    IDENTITY,
    RESOURCE,
    SEAT,
    CLASSROOM,
    MAINTENANCE,
    SUPPORT,
    DOCUMENT,
    NOTE,
    AI_RESOURCE,
    STORAGE,
    QUESTIONNAIRE,
    FUDAN_EXTENSION;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
