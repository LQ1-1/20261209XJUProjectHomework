package com.examtracker.config;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Configuration
public class PersistenceConfig {
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    MybatisPlusInterceptor interceptors() {
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        return interceptor;
    }

    @Bean
    MetaObjectHandler auditFields(Clock clock) {
        return new MetaObjectHandler() {
            @Override
            public void insertFill(MetaObject meta) {
                Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
                strictInsertFill(meta, "createdAt", Instant.class, now);
                strictInsertFill(meta, "updatedAt", Instant.class, now);
            }

            @Override
            public void updateFill(MetaObject meta) {
                if (meta.hasSetter("updatedAt")) {
                    meta.setValue("updatedAt", clock.instant().truncatedTo(ChronoUnit.MILLIS));
                }
            }
        };
    }
}
