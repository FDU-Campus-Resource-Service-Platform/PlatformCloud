package com.oriole.platform.identity;

import com.oriole.platform.common.config.CommonPersistenceConfiguration;
import com.oriole.platform.common.core.handler.SpringExceptionHandler;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@MapperScan("com.oriole.platform.identity.repository")
@Import({SpringExceptionHandler.class, CommonPersistenceConfiguration.class})
public class IdentityApplication {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    public static void main(String[] args) {
        SpringApplication.run(IdentityApplication.class, args);
    }
}
