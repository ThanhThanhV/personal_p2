package com.xdp.inv.config;

import com.xdp.lib.tenant.TenantManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.configuration.annotation.EnableBatchProcessing;
import org.springframework.batch.core.configuration.support.DefaultBatchConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.util.concurrent.Executor;


@Slf4j
@Configuration
@EnableBatchProcessing
public class BatchConfig extends DefaultBatchConfiguration {

    @Value("${batch.chunk-size:200}")
    private int chunkSize;

    @Value("${batch.max-threads:50}")
    private int maxThreads;

    @Value("${batch.core-threads:10}")
    private int coreThreads;

    @Value("${batch.queue-capacity:2000}")
    private int queueCapacity;

    @Value("${batch.keep-alive-seconds:120}")
    private int keepAliveSeconds;

    @Value("${spring.threads.virtual.enabled:true}")
    private boolean virtualThreadsEnabled;

    @Autowired
    private DataSource dataSource;

    @Override
    protected DataSource getDataSource() {
        return dataSource;
    }

    @Bean
    public PlatformTransactionManager transactionManager() {
        return new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource);
    }


    @Autowired
    TenantManager tenantManager;

    @Bean("batchTaskExecutor")
    public TaskExecutor taskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(coreThreads);
        executor.setMaxPoolSize(maxThreads);
        executor.setQueueCapacity(queueCapacity);
        executor.setKeepAliveSeconds(keepAliveSeconds);
        executor.setThreadNamePrefix("batch-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.setAllowCoreThreadTimeOut(true);
        executor.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        log.info("Batch TaskExecutor configured with core: {}, max: {}, queue: {}, virtual-threads: {}",
                coreThreads, maxThreads, queueCapacity, virtualThreadsEnabled);
        return executor;
    }


    @Bean("virtualThreadExecutor")
    public Executor virtualThreadExecutor() {
        if (virtualThreadsEnabled) {
            log.info("Virtual threads enabled, using regular executor as fallback");
        } else {
            log.info("Virtual threads disabled, using regular executor");
        }
        return taskExecutor();
    }

    @Bean
    public int chunkSize() {
        log.info("Batch chunk size configured: {}", chunkSize);
        return chunkSize;
    }
}

