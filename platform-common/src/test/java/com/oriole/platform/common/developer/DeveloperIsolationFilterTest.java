package com.oriole.platform.common.developer;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class DeveloperIsolationFilterTest {

    @AfterEach
    void clearDeveloperContext() {
        DeveloperContextHolder.clear();
    }

    @Test
    void requestDeveloperHeaderIsAvailableDuringRequestAndClearedAfterward() throws Exception {
        DeveloperIsolationFilter filter = new DeveloperIsolationFilter(new DeveloperIdentity("alice"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        request.addHeader("X-Developer", "bob");
        FilterChain chain = (servletRequest, servletResponse) ->
                assertThat(DeveloperContextHolder.get(new DeveloperIdentity("alice"))).isEqualTo("bob");

        filter.doFilter(request, response, chain);

        assertThat(DeveloperContextHolder.get(new DeveloperIdentity("alice"))).isEqualTo("alice");
    }
}
