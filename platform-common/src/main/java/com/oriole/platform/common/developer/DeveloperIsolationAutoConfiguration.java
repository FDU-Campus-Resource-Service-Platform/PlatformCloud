package com.oriole.platform.common.developer;

import jakarta.servlet.DispatcherType;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

@AutoConfiguration
public class DeveloperIsolationAutoConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "platform.developer", name = "enable", havingValue = "true")
    DeveloperIdentity developerIdentity(Environment environment) {
        return new DeveloperIdentity(environment.getRequiredProperty("platform.developer.name"));
    }

    @Bean
    @ConditionalOnClass(name = "jakarta.servlet.Filter")
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    FilterRegistrationBean<DeveloperIsolationFilter> developerIsolationFilter(
            org.springframework.beans.factory.ObjectProvider<DeveloperIdentity> identityProvider) {
        FilterRegistrationBean<DeveloperIsolationFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new DeveloperIsolationFilter(identityProvider.getIfAvailable()));
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        registration.addUrlPatterns("/*");
        return registration;
    }

}
