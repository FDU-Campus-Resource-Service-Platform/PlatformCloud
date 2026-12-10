package com.oriole.platform.maintenance;

import com.oriole.platform.common.config.CommonPersistenceConfiguration;
import com.oriole.platform.common.core.handler.SpringExceptionHandler;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@MapperScan("com.oriole.platform.maintenance.repository")
@EnableFeignClients(basePackages = {
        "com.oriole.platform.identity.api",
        "com.oriole.platform.resource.api",
        "com.oriole.platform.support.api",
        "com.oriole.platform.seat.api"
})
@Import({SpringExceptionHandler.class, CommonPersistenceConfiguration.class})
public class MaintenanceApplication {

    public static void main(String[] args) {
        SpringApplication.run(MaintenanceApplication.class, args);
    }
}
