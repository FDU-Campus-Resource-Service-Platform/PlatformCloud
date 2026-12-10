package com.oriole.platform.common.config;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.oriole.platform.common.persistence.CommonMetaObjectHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class CommonPersistenceConfiguration {

    @Bean
    public MetaObjectHandler commonMetaObjectHandler() {
        return new CommonMetaObjectHandler();
    }
}
