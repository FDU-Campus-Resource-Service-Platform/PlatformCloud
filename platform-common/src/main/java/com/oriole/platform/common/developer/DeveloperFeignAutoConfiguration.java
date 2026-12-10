package com.oriole.platform.common.developer;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.util.StringUtils;

@AutoConfiguration
@ConditionalOnClass(name = "feign.RequestInterceptor")
public class DeveloperFeignAutoConfiguration {

    @Bean
    RequestInterceptor developerFeignRequestInterceptor(
            org.springframework.beans.factory.ObjectProvider<DeveloperIdentity> identityProvider) {
        return (RequestTemplate template) -> {
            String developer = DeveloperContextHolder.get(identityProvider.getIfAvailable());
            if (StringUtils.hasText(developer)) {
                template.removeHeader(DeveloperIsolationFilter.DEVELOPER_HEADER);
                template.header(DeveloperIsolationFilter.DEVELOPER_HEADER, developer);
            }
        };
    }
}
