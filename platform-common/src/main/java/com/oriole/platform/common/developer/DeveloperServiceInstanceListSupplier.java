package com.oriole.platform.common.developer;

import java.util.List;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.Request;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

public class DeveloperServiceInstanceListSupplier implements ServiceInstanceListSupplier {

    private final ServiceInstanceListSupplier delegate;
    private final DeveloperIdentity identity;

    public DeveloperServiceInstanceListSupplier(ServiceInstanceListSupplier delegate, DeveloperIdentity identity) {
        this.delegate = delegate;
        this.identity = identity;
    }

    @Override
    public String getServiceId() {
        return delegate.getServiceId();
    }

    @Override
    public Flux<List<ServiceInstance>> get() {
        return delegate.get().map(this::selectInstances);
    }

    @Override
    public Flux<List<ServiceInstance>> get(Request request) {
        return delegate.get(request).map(this::selectInstances);
    }

    private List<ServiceInstance> selectInstances(List<ServiceInstance> instances) {
        // 路由取决于调用进程身份：本机只找自己的服务，容器始终只找公共实例。
        return instances.stream().filter(instance -> {
            String developer = instance.getMetadata().get("developer");
            return identity == null ? !StringUtils.hasText(developer) : identity.name().equals(developer);
        }).toList();
    }
}
