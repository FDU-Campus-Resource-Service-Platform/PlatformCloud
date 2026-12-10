package com.oriole.platform.common.developer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.env.StandardEnvironment;

class DeveloperIsolationEnvironmentPostProcessorTest {

    @TempDir
    Path directory;

    @Test
    void enabledDeveloperConfigurationRegistersServiceWithDeveloperMetadata() throws Exception {
        Path file = directory.resolve("dev.properties");
        Files.writeString(file, "platform.developer.name=alice\nplatform.developer.enable=true\n");
        StandardEnvironment environment = new StandardEnvironment();

        DeveloperIsolationEnvironmentPostProcessor.apply(environment, file);

        assertThat(environment.getProperty("platform.developer.name")).isEqualTo("alice");
        assertThat(environment.getProperty("spring.cloud.nacos.discovery.enabled", Boolean.class)).isTrue();
        assertThat(environment.getProperty("spring.cloud.nacos.discovery.register-enabled", Boolean.class)).isTrue();
        assertThat(environment.getProperty("spring.cloud.nacos.discovery.metadata.developer")).isEqualTo("alice");
        assertThat(environment.getProperty("spring.cloud.nacos.discovery.group")).isEqualTo("DEVELOPER_alice");
        assertThat(environment.getProperty("spring.cloud.nacos.config.group")).isNull();
        assertThat(environment.getProperty("spring.cloud.nacos.discovery.ip")).isEqualTo("127.0.0.1");
    }

    @Test
    void disabledDeveloperConfigurationDoesNotEnableRegistration() throws Exception {
        Path file = directory.resolve("dev.properties");
        Files.writeString(file, "platform.developer.name=alice\nplatform.developer.enable=false\n");
        StandardEnvironment environment = new StandardEnvironment();

        DeveloperIsolationEnvironmentPostProcessor.apply(environment, file);

        assertThat(environment.getProperty("spring.cloud.nacos.discovery.register-enabled")).isNull();
    }

    @Test
    void invalidDeveloperNameIsRejected() throws Exception {
        Path file = directory.resolve("dev.properties");
        Files.writeString(file, "platform.developer.name=alice/test\nplatform.developer.enable=true\n");

        assertThatThrownBy(() -> DeveloperIsolationEnvironmentPostProcessor.apply(new StandardEnvironment(), file))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("platform.developer.name");
    }

    @Test
    void findsDeveloperConfigurationAtRepositoryRootWhenStartedFromModuleDirectory() throws Exception {
        Path repository = directory.resolve("repository");
        Path module = repository.resolve("platform-identity-service/platform-identity-biz");
        Files.createDirectories(module);
        Files.createFile(repository.resolve(".git"));

        assertThat(DeveloperIsolationEnvironmentPostProcessor.locatePropertiesFile(module))
                .isEqualTo(repository.resolve("dev.properties"));
    }

    @Test
    void testProfileDoesNotEnableDeveloperRegistration() throws Exception {
        Path file = directory.resolve("dev.properties");
        Files.writeString(file, "platform.developer.name=alice\nplatform.developer.enable=true\n");
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("test");
        DeveloperIsolationEnvironmentPostProcessor.applyForProfile(environment, file);

        assertThat(environment.getProperty("spring.cloud.nacos.discovery.register-enabled")).isNull();
    }

    @Test
    void nonDevProfileDoesNotEnableDeveloperRegistration() throws Exception {
        Path file = directory.resolve("dev.properties");
        Files.writeString(file, "platform.developer.name=alice\nplatform.developer.enable=true\n");
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("prod");

        DeveloperIsolationEnvironmentPostProcessor.applyForProfile(environment, file);

        assertThat(environment.getProperty("spring.cloud.nacos.discovery.register-enabled")).isNull();
    }
}
