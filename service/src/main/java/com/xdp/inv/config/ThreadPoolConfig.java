package com.xdp.inv.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Configuration
public class ThreadPoolConfig {

    @Bean(name = "inventoryReplayPool", destroyMethod = "shutdown")
    public ExecutorService inventoryReplayPool() {
        // Pool đầy thì để job đã lưu chờ polling. Tuyệt đối không tính WAC trên thread phê duyệt.
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32),
                namedThreadFactory("inventory-replay"), new ThreadPoolExecutor.AbortPolicy());
    }

    /*
     * IO Pool
     *
     * Dùng cho:
     * - Call API
     * - DB query blocking
     * - Read/write file
     * - Export/import
     * - Kafka blocking handler
     * - Redis blocking operation
     *
     * Đặc điểm:
     * - Task thường chờ IO/network
     * - Không dùng nhiều CPU
     * - Có thể scale thread cao hơn số core CPU
     */
    @Bean(name = "ioPool", destroyMethod = "shutdown")
    public ExecutorService ioPool() {
        int cpu = Runtime.getRuntime().availableProcessors();

        /*
         * Core thread:
         * số thread luôn giữ sống.
         */
        int coreSize = Math.max(8, cpu * 2);

        /*
         * Max thread:
         * số thread tối đa khi traffic tăng mạnh.
         */
        int maxSize = Math.max(16, cpu * 4);

        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                /*
                 * Core pool size.
                 */
                coreSize,

                /*
                 * Max pool size.
                 */
                maxSize,

                /*
                 * Thread idle timeout.
                 */
                60L,
                TimeUnit.SECONDS,

                /*
                 * Queue chứa task chờ xử lý.
                 *
                 * Không nên quá lớn:
                 * queue lớn sẽ che giấu bottleneck
                 * và gây tăng RAM.
                 */
                new LinkedBlockingQueue<>(1000),

                /*
                 * Custom thread factory để đặt tên thread.
                 */
                namedThreadFactory("io-pool"),

                /*
                 * Khi pool + queue full:
                 * request sẽ chạy ở caller thread.
                 *
                 * Giúp back pressure thay vì reject ngay.
                 */
                new ThreadPoolExecutor.CallerRunsPolicy()
        );

        /*
         * Cho phép core thread timeout.
         *
         * Giúp giảm resource khi traffic thấp.
         */
        executor.allowCoreThreadTimeOut(true);

        log.info(
                "---> Created IO pool: core={}, max={}, queue={}",
                coreSize,
                maxSize,
                1000
        );

        return executor;
    }

    /*
     * CPU Pool
     *
     * Dùng cho:
     * - Tính toán nặng
     * - Mapping lớn
     * - Generate Excel/PDF
     * - Encryption
     * - Compression
     * - Business logic CPU intensive
     *
     * Đặc điểm:
     * - Không nên nhiều hơn số core CPU
     * - Nếu thread quá nhiều sẽ context switching mạnh
     */
    @Bean(name = "cpuPool", destroyMethod = "shutdown")
    public ExecutorService cpuPool() {
        int cpu = Runtime.getRuntime().availableProcessors();

        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                /*
                 * CPU pool nên bằng số core CPU.
                 */
                cpu,
                /*
                 * Fixed pool.
                 */
                cpu,
                /*
                 * Không dùng vì fixed pool.
                 */
                0L,
                TimeUnit.MILLISECONDS,
                /*
                 * Queue task CPU.
                 */
                new LinkedBlockingQueue<>(cpu * 100),
                /*
                 * Thread factory.
                 */
                namedThreadFactory("cpu-pool"),
                /*
                 * Back pressure policy.
                 */
                new ThreadPoolExecutor.CallerRunsPolicy()
        );

        log.info(
                "---> Created CPU pool: size={}, queue={}",
                cpu,
                cpu * 100
        );

        return executor;
    }

    /*
     * Virtual Thread Pool (Java 21+)
     *
     * Dùng cho:
     * - Massive blocking IO
     * - Hàng chục nghìn request đồng thời
     * - REST call
     * - JDBC blocking
     * - Kafka consumer blocking
     * - File IO
     *
     * Ưu điểm:
     * - Scale cực lớn
     * - Nhẹ hơn platform thread rất nhiều
     * - Không cần pool size lớn
     *
     * NOTE:
     * Không phù hợp cho:
     * - CPU intensive task
     * - Loop tính toán nặng
     * - Encryption lớn
     */
    @Bean(name = "virtualIoPool", destroyMethod = "close")
    public ExecutorService virtualIoPool() {
        log.info("---> Created Virtual IO pool");
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /*
     * Thread factory dùng chung.
     *
     * Giúp:
     * - dễ debug
     * - dễ monitor
     * - dễ đọc log
     */
    private ThreadFactory namedThreadFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger(0);

        return runnable -> {
            Thread thread = new Thread(runnable);

            /*
             * Ví dụ:
             * io-pool-1
             * cpu-pool-2
             */
            thread.setName(
                    prefix + "-" + counter.incrementAndGet()
            );

            /*
             * Không dùng daemon để tránh
             * task bị kill giữa chừng.
             */
            thread.setDaemon(false);

            return thread;
        };
    }

}
