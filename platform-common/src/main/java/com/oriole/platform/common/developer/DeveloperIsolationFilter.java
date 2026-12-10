package com.oriole.platform.common.developer;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

public class DeveloperIsolationFilter extends OncePerRequestFilter {

    public static final String DEVELOPER_HEADER = "X-Developer";
    private static final Pattern VALID_DEVELOPER_NAME = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final DeveloperIdentity identity;

    public DeveloperIsolationFilter(DeveloperIdentity identity) {
        this.identity = identity;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String developer = request.getHeader(DEVELOPER_HEADER);
        if (StringUtils.hasText(developer) && VALID_DEVELOPER_NAME.matcher(developer).matches()) {
            DeveloperContextHolder.set(developer);
        } else if (identity != null) {
            DeveloperContextHolder.set(identity.name());
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            DeveloperContextHolder.clear();
        }
    }
}
