package com.oriole.platform;

import java.util.UUID;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 测试进程即使继承开发机的数据库环境变量，也只允许使用本次上下文的 H2 库。 */
@ActiveProfiles("test")
public abstract class IsolatedDatabaseTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.hikari.jdbc-url", () -> url);
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.flyway.url", () -> url);
        registry.add("spring.flyway.user", () -> "sa");
        registry.add("spring.flyway.password", () -> "");
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("platform.scheduling.enabled", () -> false);
        registry.add("identity.bootstrap.username", () -> "test-admin");
        registry.add("identity.bootstrap.password", () -> "TestAdminPassword123!");
        registry.add("identity.bootstrap.token", () -> "test-bootstrap-token");
    }
}
