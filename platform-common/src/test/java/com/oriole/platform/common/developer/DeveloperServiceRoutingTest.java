package com.oriole.platform.common.developer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import feign.FeignException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.GetMapping;

class DeveloperServiceRoutingTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ProbeConfiguration.class)
            .withPropertyValues("spring.cloud.loadbalancer.retry.enabled=false");

    @AfterEach
    void clearDeveloperContext() {
        DeveloperContextHolder.clear();
    }

    @Test
    void localFeignSelectsOwnInstanceWithoutUsingGatewayOrOtherDevelopers() throws Exception {
        HttpServer own = server("alice");
        HttpServer other = server("bob");
        HttpServer shared = server("server");
        try {
            runner.withBean(DeveloperIdentity.class, () -> new DeveloperIdentity("alice"))
                    .withPropertyValues(instance(0, own, "alice"))
                    .withPropertyValues(instance(1, other, "bob"))
                    .withPropertyValues(instance(2, shared, ""))
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        // 请求中的其他开发者标识不能改变本机进程的实例选择。
                        DeveloperContextHolder.set("bob");
                        assertThat(context.getBean(ProbeClient.class).call()).isEqualTo("alice");
                    });
        } finally {
            own.stop(0);
            other.stop(0);
            shared.stop(0);
        }
    }

    @Test
    void serverFeignIgnoresDeveloperHeaderAndOnlyUsesServerInstances() throws Exception {
        HttpServer personal = server("alice");
        HttpServer shared = server("server");
        try {
            runner.withPropertyValues(instance(0, personal, "alice"))
                    .withPropertyValues(instance(1, shared, ""))
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        DeveloperContextHolder.set("alice");
                        assertThat(context.getBean(ProbeClient.class).call()).isEqualTo("server");
                    });
        } finally {
            personal.stop(0);
            shared.stop(0);
        }
    }

    @Test
    void missingLocalDependencyDoesNotFallBackToServerOrAnotherDeveloper() throws Exception {
        HttpServer other = server("bob");
        HttpServer shared = server("server");
        try {
            runner.withBean(DeveloperIdentity.class, () -> new DeveloperIdentity("alice"))
                    .withPropertyValues(instance(0, other, "bob"))
                    .withPropertyValues(instance(1, shared, ""))
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThatThrownBy(() -> context.getBean(ProbeClient.class).call())
                                .isInstanceOf(FeignException.ServiceUnavailable.class);
                    });
        } finally {
            other.stop(0);
            shared.stop(0);
        }
    }

    private HttpServer server(String name) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/probe", exchange -> {
            byte[] body = name.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        return server;
    }

    private String[] instance(int index, HttpServer server, String developer) {
        String prefix = "spring.cloud.discovery.client.simple.instances.routing-probe[" + index + "]";
        return new String[] {
                prefix + ".uri=http://127.0.0.1:" + server.getAddress().getPort(),
                prefix + ".metadata.developer=" + developer
        };
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @EnableFeignClients(clients = ProbeClient.class)
    static class ProbeConfiguration {
    }

    @FeignClient(name = "routing-probe")
    interface ProbeClient {
        @GetMapping("/probe")
        String call();
    }
}
