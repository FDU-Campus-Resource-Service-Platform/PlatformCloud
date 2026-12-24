package com.oriole.platform.classroom;

import com.oriole.platform.common.config.CommonPersistenceConfiguration;
import com.oriole.platform.common.core.handler.SpringExceptionHandler;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@MapperScan("com.oriole.platform.classroom.repository")
@EnableFeignClients(basePackages = {"com.oriole.platform.identity.api", "com.oriole.platform.resource.api",
        "com.oriole.platform.seat.api", "com.oriole.platform.support.api"})
@Import({SpringExceptionHandler.class, CommonPersistenceConfiguration.class})
public class ClassroomApplication {

    public static void main(String[] args) {
        SpringApplication.run(ClassroomApplication.class, args);
    }
}
