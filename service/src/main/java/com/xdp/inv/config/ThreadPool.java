package com.xdp.inv.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

@Configuration
@Slf4j
public class ThreadPool {
    @Bean(name = "ioPool", destroyMethod = "shutdown")
    public ExecutorService ioPool() {
        int coreSize = Math.max(4, Runtime.getRuntime().availableProcessors() / 2);
        int maxSize = Math.max(8, Runtime.getRuntime().availableProcessors());

        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                coreSize, maxSize,
                60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(20000),
                new ThreadFactory() {
                    private final AtomicInteger counter = new AtomicInteger(0);
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r);
                        t.setName("io-pool-" + counter.incrementAndGet());
                        t.setDaemon(false);
                        return t;
                    }
                },
                new ThreadPoolExecutor.CallerRunsPolicy()
        );

        log.info("Created IO thread pool: core={}, max={}", coreSize, maxSize);
        return executor;
    }

    @Bean(name = "cpuPool", destroyMethod = "shutdown")
    public ExecutorService cpuPool() {
        int parallelism = Math.max(4, Runtime.getRuntime().availableProcessors());
        ExecutorService executor = Executors.newWorkStealingPool(parallelism);
        log.info("Created CPU thread pool: parallelism={}", parallelism);
        return executor;
    }


}
