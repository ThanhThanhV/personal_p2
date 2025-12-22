package com.xdp.inv.service.external;

import com.xdp.inv.dto.erp.PeriodDTO;
import com.xdp.inv.dto.erp.TransCoaDTO;
import com.xdp.inv.utils.DateUtils;
import com.xdp.lib.dto.RequestContext;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.*;

@Slf4j
@Service
public class ExecuteErpMdService extends AbstractExternalService {

    @Value("${nspace.service.md.URL:nothing}")
    private String baseUrl;

    @Value("${nspace.service.md.key:nothing}")
    private String serviceKey;

    public ExecuteErpMdService(RedissonClient redissonClient) {
        super(redissonClient);
    }

    @Override
    protected String serviceName() {
        return "MD-SERVICE";
    }

    @Override
    protected String serviceBaseUrl() {
        return baseUrl;
    }

    @Override
    protected HttpHeaders buildHeaders(RequestContext context) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(context.getCompanyId()));
        headers.set("uid", context.getRequester());
        headers.set("key", serviceKey);
        return headers;
    }

    @Getter
    public enum MdContextPath {
        TRANSACTION_COA("TRANSACTION_COA", "/erp/trans-coa/list-trans-by-code/"),
        PERIOD_BY_DATES("PERIOD_BY_DATES", "/erp/period/get-period-by-dates");

        private final String key;
        private final String path;

        MdContextPath(String key, String path) {
            this.key = key;
            this.path = path;
        }

    }

    public TransCoaDTO getTransByCode(
            RequestContext context,
            String transCode
    ) {
        if (ObjectUtils.isEmpty(transCode)) {
            return null;
        }

        MdContextPath api = MdContextPath.TRANSACTION_COA;

        // 1. cache
        TransCoaDTO cached = getFromCache(context, api.getKey(), transCode);
        if (cached != null) {
            return cached;
        }

        // 2. build URL
        String url = UriComponentsBuilder
                .fromHttpUrl(serviceBaseUrl())
                .path(api.getPath())
                .pathSegment(transCode)
                .build()
                .toUriString();

        // 3. fetch
        List<TransCoaDTO> list = fetch(context, url, HttpMethod.GET, null,
                new ParameterizedTypeReference<>() {
                }
        );

        if (ObjectUtils.isEmpty(list)) {
            return null;
        }

        TransCoaDTO dto = list.getFirst();
        putToCache(context, api.getKey(), transCode, dto);
        return dto;
    }

    public Map<String, PeriodDTO> getPeriodByMap(RequestContext context, List<Date> dates) {
        MdContextPath api = MdContextPath.PERIOD_BY_DATES;

        List<String> formatDates = DateUtils.formatDates(dates);
        Map<String, PeriodDTO> result = new HashMap<>();
        List<String> missingDates = new ArrayList<>();

        for (String date : formatDates) {
            PeriodDTO cached = getFromCache(context, api.getKey(), date);

            if (cached != null) {
                result.put(date, cached);
            } else {
                missingDates.add(date);
            }
        }

        if (ObjectUtils.isNotEmpty(missingDates)) {
            String url = UriComponentsBuilder
                    .fromHttpUrl(serviceBaseUrl())
                    .path(api.getPath())
                    .build()
                    .toUriString();

            Map<String, Object> payload = new HashMap<>();
            payload.put("dates", missingDates);

            Map<String, PeriodDTO> fetched = fetch(context, url, HttpMethod.POST, payload,
                    new ParameterizedTypeReference<>() {
                    }
            );

            if (ObjectUtils.isNotEmpty(fetched)) {
                for (var e : fetched.entrySet()) {
                    putToCache(context, api.getKey(), e.getKey(), e.getValue());
                    result.put(e.getKey(), e.getValue());
                }
            }
        }

        return result;
    }

}