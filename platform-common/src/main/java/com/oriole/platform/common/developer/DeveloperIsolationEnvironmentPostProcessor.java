package com.oriole.platform.common.developer;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;
import org.springframework.boot.context.event.ApplicationPreparedEvent;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;
import org.springframework.context.ApplicationListener;

public class DeveloperIsolationEnvironmentPostProcessor
        implements ApplicationListener<ApplicationPreparedEvent>, Ordered {

    private static final Pattern VALID_DEVELOPER_NAME = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    public void onApplicationEvent(ApplicationPreparedEvent event) {
        ConfigurableEnvironment environment = (ConfigurableEnvironment) event.getApplicationContext().getEnvironment();
        applyForProfile(environment, locatePropertiesFile(Path.of(System.getProperty("user.dir"))));
    }

    static void applyForProfile(ConfigurableEnvironment environment, Path propertiesFile) {
        if (!environment.acceptsProfiles(org.springframework.core.env.Profiles.of("dev"))
                || environment.acceptsProfiles(org.springframework.core.env.Profiles.of("test"))) {
            return;
        }
        apply(environment, propertiesFile);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 4;
    }

    static void apply(ConfigurableEnvironment environment, Path propertiesFile) {
        if (!Files.isRegularFile(propertiesFile)) {
            return;
        }

        Properties fileProperties = new Properties();
        try (Reader reader = Files.newBufferedReader(propertiesFile, StandardCharsets.UTF_8)) {
            fileProperties.load(reader);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read local developer configuration: " + propertiesFile, exception);
        }

        String enabled = fileProperties.getProperty("platform.developer.enable", "false").trim();
        String name = fileProperties.getProperty("platform.developer.name", "").trim();
        if (!Boolean.parseBoolean(enabled) || !StringUtils.hasText(name)) {
            return;
        }
        if (!VALID_DEVELOPER_NAME.matcher(name).matches()) {
            throw new IllegalStateException("platform.developer.name must contain 1-64 letters, numbers, dots, underscores, or hyphens");
        }

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("platform.developer.enable", true);
        properties.put("platform.developer.name", name);
        properties.put("spring.cloud.nacos.discovery.enabled", true);
        properties.put("spring.cloud.nacos.discovery.register-enabled", true);
        properties.put("spring.cloud.nacos.discovery.metadata.developer", name);
        // 各电脑使用相同回环地址和端口，以 cluster 区分，避免 Nacos 实例互相覆盖。
        properties.put("spring.cloud.nacos.discovery.cluster-name", "developer-" + name);

        // 个人实例仅供同一台电脑上的微服务访问，服务器不回调个人实例。
        properties.put("spring.cloud.nacos.discovery.ip", "127.0.0.1");
        environment.getPropertySources().addFirst(new MapPropertySource("platformDeveloperProperties", properties));
    }

    static Path locatePropertiesFile(Path workingDirectory) {
        Path directory = workingDirectory.toAbsolutePath().normalize();
        while (directory != null) {
            if (Files.exists(directory.resolve(".git"))) {
                return directory.resolve("dev.properties");
            }
            directory = directory.getParent();
        }
        return workingDirectory.resolve("dev.properties");
    }
}
