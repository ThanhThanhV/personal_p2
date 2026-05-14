package com.xdp.inv.config;

import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.classic.HttpClient;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.core5.http.io.SocketConfig;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Slf4j
@Configuration
public class RestClientConfig {

    /**
     * Tổng số connection tối đa toàn hệ thống.
     */
    private static final int MAX_TOTAL_CONNECTIONS = 300;

    /**
     * Số connection tối đa tới cùng 1 host/service.
     */
    private static final int MAX_CONNECTIONS_PER_ROUTE = 100;

    /**
     * Timeout tạo TCP connection tới server đích.
     */
    private static final int CONNECT_TIMEOUT_SECONDS = 10;

    /**
     * Timeout chờ lấy connection từ pool.
     */
    private static final int CONNECTION_REQUEST_TIMEOUT_SECONDS = 5;

    /**
     * Timeout đọc dữ liệu response/socket.
     */
    private static final int RESPONSE_TIMEOUT_SECONDS = 60;

    /**
     * Số lần retry khi gặp lỗi mạng tạm thời.
     */
    private static final int RETRY_COUNT = 2;

    /**
     * Delay giữa các lần retry.
     */
    private static final int RETRY_INTERVAL_SECONDS = 1;

    @Bean
    public PoolingHttpClientConnectionManager poolingHttpClientConnectionManager() {
        PoolingHttpClientConnectionManager manager =
                new PoolingHttpClientConnectionManager();

        /*
         * Tổng số connection tối đa toàn hệ thống.
         */
        manager.setMaxTotal(MAX_TOTAL_CONNECTIONS);

        /*
         * Max connection tới cùng 1 service.
         */
        manager.setDefaultMaxPerRoute(MAX_CONNECTIONS_PER_ROUTE);

        /*
         * Config timeout tạo TCP connection.
         */
        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(
                        Timeout.ofSeconds(CONNECT_TIMEOUT_SECONDS)
                )
                .build();

        /*
         * Config timeout đọc dữ liệu socket/response.
         */
        SocketConfig socketConfig = SocketConfig.custom()
                .setSoTimeout(
                        Timeout.ofSeconds(RESPONSE_TIMEOUT_SECONDS)
                )
                .build();

        manager.setDefaultConnectionConfig(connectionConfig);
        manager.setDefaultSocketConfig(socketConfig);

        return manager;
    }

    @Bean
    public HttpClient httpClient(
            PoolingHttpClientConnectionManager connectionManager
    ) {
        /*
         * Config request runtime.
         */
        RequestConfig requestConfig = RequestConfig.custom()
                /*
                 * Timeout chờ lấy connection từ pool.
                 */
                .setConnectionRequestTimeout(
                        Timeout.ofSeconds(CONNECTION_REQUEST_TIMEOUT_SECONDS)
                )

                .build();

        return HttpClientBuilder.create()
                /*
                 * Sử dụng connection pool.
                 */
                .setConnectionManager(connectionManager)

                /*
                 * Config request mặc định.
                 */
                .setDefaultRequestConfig(requestConfig)

                /*
                 * Retry khi lỗi mạng tạm thời.
                 *
                 * NOTE:
                 * Không nên retry API POST ghi dữ liệu
                 * nếu API không idempotent.
                 */
                .setRetryStrategy(
                        new DefaultHttpRequestRetryStrategy(
                                RETRY_COUNT,
                                TimeValue.ofSeconds(RETRY_INTERVAL_SECONDS)
                        )
                )

                /*
                 * Tự động clear connection idle.
                 */
                .evictIdleConnections(
                        TimeValue.ofSeconds(30)
                )

                /*
                 * Clear connection hết hạn.
                 */
                .evictExpiredConnections()

                .build();
    }

    @Bean
    public ClientHttpRequestFactory clientHttpRequestFactory(
            HttpClient httpClient
    ) {
        /*
         * Spring request factory sử dụng Apache HttpClient.
         */
        return new HttpComponentsClientHttpRequestFactory(httpClient);
    }

    @Bean
    public RestClient.Builder restClientBuilder(
            ClientHttpRequestFactory requestFactory
    ) {

        return RestClient.builder()
                /*
                 * Gắn Apache HttpClient custom.
                 */
                .requestFactory(requestFactory)

                /*
                 * Header mặc định.
                 */
                .defaultHeader("Accept", "application/json")
                .defaultHeader("Content-Type", "application/json")

                /*
                 * Handle HTTP status lỗi.
                 */
                .defaultStatusHandler(
                        HttpStatusCode::isError,
                        (request, response) -> {

                            byte[] body =
                                    response.getBody().readAllBytes();

                            throw new RestClientResponseException(
                                    "Call API error: " + response.getStatusCode(),
                                    response.getStatusCode().value(),
                                    response.getStatusText(),
                                    response.getHeaders(),
                                    body,
                                    null
                            );
                        }
                )

                /*
                 * Log request/response.
                 */
                .requestInterceptor((request, body, execution) -> {

                    long start = System.currentTimeMillis();

                    try {

                        var response =
                                execution.execute(request, body);

                        log.info(
                                "---> RestClient {} {} - Status: {} - Time: {}ms",
                                request.getMethod(),
                                request.getURI(),
                                response.getStatusCode(),
                                System.currentTimeMillis() - start
                        );

                        return response;

                    } catch (Exception e) {

                        log.error(
                                "---> RestClient failed {} {} - Time: {}ms - Error: {}",
                                request.getMethod(),
                                request.getURI(),
                                System.currentTimeMillis() - start,
                                e.getMessage(),
                                e
                        );

                        throw e;
                    }
                });
    }

    @Bean
    public RestClient restClient(RestClient.Builder builder) {
        /*
         * RestClient dùng chung toàn hệ thống.
         */
        return builder.build();
    }

}