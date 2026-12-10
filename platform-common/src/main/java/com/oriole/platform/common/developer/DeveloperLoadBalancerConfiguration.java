package com.oriole.platform.common.developer;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;

public class DeveloperLoadBalancerConfiguration {

    @Bean
    ServiceInstanceListSupplier developerServiceInstanceListSupplier(
            ConfigurableApplicationContext context, ObjectProvider<DeveloperIdentity> identityProvider) {
        ServiceInstanceListSupplier delegate = ServiceInstanceListSupplier.builder()
                .withBlockingDiscoveryClient()
                .withCaching()
                .build(context);
        return new DeveloperServiceInstanceListSupplier(delegate, identityProvider.getIfAvailable());
    }
}
