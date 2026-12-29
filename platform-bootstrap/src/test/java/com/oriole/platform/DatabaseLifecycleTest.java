package com.oriole.platform;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseLifecycleTest {

    private final String url = "jdbc:h2:mem:" + UUID.randomUUID()
            + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
    private final JdbcTemplate database = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
    private final ApplicationContextRunner application = new ApplicationContextRunner()
            .withUserConfiguration(PlatformApplication.class)
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withPropertyValues("spring.config.location=classpath:/application.yml", "spring.profiles.active=test",
                    "spring.datasource.url=" + url, "spring.datasource.hikari.jdbc-url=" + url,
                    "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
                    "spring.datasource.password=", "spring.flyway.url=" + url, "spring.flyway.user=sa",
                    "spring.flyway.password=", "spring.flyway.enabled=true", "platform.scheduling.enabled=false");

    @Test
    void recreatingTheEntireContextRetainsDataAndHistory() {
        application.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(Flyway.class).info().pending()).isEmpty();
            context.getBean(JdbcTemplate.class).update(
                    "INSERT INTO resource_campuses(code, name) VALUES ('RESTART', '重启验证')");
        });
        var migrations = database.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Long.class);
        assertThat(migrations).isPositive();
        application.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(Flyway.class).info().pending()).isEmpty();
            var jdbc = context.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Long.class))
                    .isEqualTo(migrations);
            assertThat(jdbc.queryForObject("SELECT name FROM resource_campuses WHERE code='RESTART'", String.class))
                    .isEqualTo("重启验证");
        });
    }

    @Test
    void existingSchemaWithoutHistoryIsNotSilentlyAdopted() {
        database.execute("CREATE TABLE legacy_catalog (id BIGINT PRIMARY KEY)");
        database.update("INSERT INTO legacy_catalog VALUES (1)");
        application.run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(FlywayException.class);
        });
        assertThat(database.queryForObject("SELECT COUNT(*) FROM legacy_catalog", Long.class)).isOne();
        assertThat(database.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = 'public' AND table_name IN ('identity_users', 'flyway_schema_history')
                """, Long.class)).isZero();
    }
}
