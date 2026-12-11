package com.bulkbridge.config;

import com.bulkbridge.customer.validation.CustomerValidator;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
@EnableConfigurationProperties(ImportProperties.class)
public class ImportConfiguration {
    @Bean
    CustomerValidator customerValidator() {
        return new CustomerValidator();
    }

    @Bean("importExecutor")
    ThreadPoolTaskExecutor importExecutor(ImportProperties properties) {
        if (properties.getMaxPoolSize() < properties.getCorePoolSize()) {
            throw new IllegalArgumentException(
                    "Max worker count must be at least core worker count");
        }
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.getCorePoolSize());
        executor.setMaxPoolSize(properties.getMaxPoolSize());
        executor.setQueueCapacity(properties.getQueueCapacity());
        executor.setThreadNamePrefix("import-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }
}
