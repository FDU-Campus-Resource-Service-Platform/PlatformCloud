package com.oriole.platform.common.developer;

import com.alibaba.ttl.TransmittableThreadLocal;
import org.springframework.util.StringUtils;

public final class DeveloperContextHolder {

    private static final TransmittableThreadLocal<String> DEVELOPER = new TransmittableThreadLocal<>();

    private DeveloperContextHolder() {
    }

    public static void set(String developer) {
        DEVELOPER.set(developer);
    }

    public static String get(DeveloperIdentity identity) {
        String requestDeveloper = DEVELOPER.get();
        if (StringUtils.hasText(requestDeveloper)) {
            return requestDeveloper;
        }
        return identity == null ? null : identity.name();
    }

    public static void clear() {
        DEVELOPER.remove();
    }
}
