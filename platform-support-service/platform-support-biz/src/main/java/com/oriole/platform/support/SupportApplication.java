package com.oriole.platform.support;

import com.oriole.platform.common.config.CommonPersistenceConfiguration;
import com.oriole.platform.common.core.handler.SpringExceptionHandler;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@MapperScan("com.oriole.platform.support.repository")
@EnableFeignClients(basePackages = "com.oriole.platform.identity.api")
@Import({SpringExceptionHandler.class, CommonPersistenceConfiguration.class})
public class SupportApplication {

    public static void main(String[] args) {
        SpringApplication.run(SupportApplication.class, args);
    }
}
