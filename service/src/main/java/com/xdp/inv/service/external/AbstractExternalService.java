package com.xdp.inv.service.external;

import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.client.RestTemplate;

import java.util.concurrent.TimeUnit;

@Slf4j
@RequiredArgsConstructor
public abstract class AbstractExternalService {

    @Value("${nspace.service.application:scm-inv-service}")
    protected String application;

    protected static final long CACHE_TTL_MINUTES = 10;

        protected final RedissonClient redissonClient;
    protected final RestTemplate restTemplate = new RestTemplate();

    /**
     * MD-SERVICE ...
     */
    protected abstract String serviceName();

    /**
     * Url cua Service
     */
    protected abstract String serviceBaseUrl();

    /**
     * Headers rieng cua tung service
     */
    protected abstract HttpHeaders buildHeaders(RequestContext context);

    protected <T> T getFromCache(
            RequestContext context,
            String apiKey,
            String businessKey
    ) {
        if (ObjectUtils.isEmpty(businessKey)) {
            return null;
        }

        return (T) redissonClient
                .getBucket(buildCacheKey(context, apiKey, businessKey))
                .get();
    }

    protected <T> void putToCache(
            RequestContext context,
            String apiKey,
            String businessKey,
            T data
    ) {
        if (ObjectUtils.isEmpty(businessKey) || ObjectUtils.isEmpty(data)) {
            return;
        }

        redissonClient
                .getBucket(buildCacheKey(context, apiKey, businessKey))
                .set(data, CACHE_TTL_MINUTES, TimeUnit.MINUTES);
    }

    protected String buildCacheKey(
            RequestContext context,
            String apiKey,
            String businessKey
    ) {
        return serviceName()
                + ":"
                + context.getCompanyId()
                + ":"
                + apiKey
                + ":"
                + businessKey;
    }

    protected <T> T fetch(
            RequestContext context,
            String fullUrl,
            HttpMethod method,
            Object body,
            ParameterizedTypeReference<BaseResponse<T>> responseType
    ) {
        try {
            HttpEntity<?> request = new HttpEntity<>(body, buildHeaders(context));
            var response = restTemplate.exchange(fullUrl, method, request, responseType);

            return ObjectUtils.isEmpty(response.getBody()) ? null : response.getBody().getData();

        } catch (Exception e) {
            log.error(
                    "---> {} ERROR | API [{}]",
                    serviceName(),
                    fullUrl,
                    e
            );
            throw new BusinessException(serviceName() + "_ERROR", e.getMessage());
        }
    }

}
