package com.oriole.platform.common.developer;

import static org.assertj.core.api.Assertions.assertThat;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class DeveloperFeignAutoConfigurationTest {

    @Test
    void addsLocalDeveloperIdentityToFeignRequests() {
        StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
        beanFactory.addBean("developerIdentity", new DeveloperIdentity("alice"));
        RequestInterceptor interceptor = new DeveloperFeignAutoConfiguration()
                .developerFeignRequestInterceptor(beanFactory.getBeanProvider(DeveloperIdentity.class));
        RequestTemplate request = new RequestTemplate();

        interceptor.apply(request);

        assertThat(request.headers()).containsKey("X-Developer");
        assertThat(request.headers().get("X-Developer")).containsExactly("alice");
    }
}
