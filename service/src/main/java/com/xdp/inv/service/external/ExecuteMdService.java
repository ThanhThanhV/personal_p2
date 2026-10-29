package com.xdp.inv.service.external;

import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ExecuteMdService extends AbstractExternalService {

    @Value("${nspace.service.md.URL:nothing}")
    private String baseUrl;

    @Value("${nspace.service.md.key:nothing}")
    private String serviceKey;

    public ExecuteMdService(RedissonClient redissonClient) {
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
        TEMPLATE("TEMPLATE_DATA_BY_GROUP", "/template/data-by-group");

        private final String key;
        private final String path;

        MdContextPath(String key, String path) {
            this.key = key;
            this.path = path;
        }

    }

    public Map<String, Object> getTemplateDataByGroup(
            RequestContext context,
            String group
    ) {
        return getTemplateDataByGroup(context, group, this.application, null);
    }

    public Map<String, Object> getTemplateDataByGroup(
            RequestContext context,
            String group,
            ApplicationConstants.ExportType exportType
    ) {
        return getTemplateDataByGroup(context, group, this.application, exportType);
    }

    public Map<String, Object> getTemplateDataByGroup(
            RequestContext context,
            String group,
            String application,
            ApplicationConstants.ExportType exportType
    ) {
        if (ObjectUtils.isEmpty(application)) {
            application = this.application;
        }

        MdContextPath api = MdContextPath.TEMPLATE;

        // build URL
        String url = UriComponentsBuilder
                .fromUriString(serviceBaseUrl())
                .path(api.getPath())
                .queryParam("group", group)
                .queryParam("apps", application)
                .build()
                .toUriString();

        // fetch
        List<Map<String, Object>> list = fetch(context, url, HttpMethod.GET, null,
                new ParameterizedTypeReference<>() {
                }
        );

        if (ObjectUtils.isEmpty(list)) {
            return Map.of();
        }

        return pickEffective(list, exportType);
    }

    public static Map<String, Object> pickEffective(List<Map<String, Object>> list,
                                                    ApplicationConstants.ExportType exportType) {
        if (list == null || list.isEmpty()) {
            return null;
        }

        // long now = System.currentTimeMillis();

        return list.stream()
                .map(m -> {
                    Object v = m.get("effectiveDate");
                    Long epoch = parseToEpoch(v);
                    return epoch == null ? null : Map.entry(epoch, m);
                })
                .filter(Objects::nonNull)
                .filter(e -> ObjectUtils.isEmpty(exportType) || isTemplateFormatSupported(e.getValue(), exportType))
                // .filter(e -> e.getKey() <= now)
                .sorted(Map.Entry.<Long, Map<String, Object>>comparingByKey().reversed())
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private static Long parseToEpoch(Object value) {
        if (value == null) {
            return null;
        }

        /*
         * Epoch milli
         */
        if (value instanceof Number number) {
            return number.longValue();
        }

        /*
         * Instant
         */
        if (value instanceof Instant instant) {
            return instant.toEpochMilli();
        }

        /*
         * LocalDateTime
         */
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli();
        }

        /*
         * LocalDate
         */
        if (value instanceof LocalDate localDate) {
            return localDate
                    .atStartOfDay(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli();
        }

        /*
         * String
         */
        if (value instanceof String s) {

            if (s.isBlank()) {
                return null;
            }

            /*
             * ISO Instant
             * 2026-05-11T10:00:00Z
             */
            try {
                return Instant.parse(s)
                        .toEpochMilli();
            } catch (Exception ignore) {
            }

            /*
             * Offset datetime
             * 2026-05-11T10:00:00+07:00
             */
            try {
                return OffsetDateTime.parse(s)
                        .toInstant()
                        .toEpochMilli();
            } catch (Exception ignore) {
            }

            /*
             * +0700
             * 2026-05-11T10:00:00+0700
             */
            try {

                DateTimeFormatter formatter =
                        DateTimeFormatter.ofPattern(
                                "yyyy-MM-dd'T'HH:mm:ssZ"
                        );

                return OffsetDateTime
                        .parse(s, formatter)
                        .toInstant()
                        .toEpochMilli();

            } catch (Exception ignore) {
            }

            /*
             * yyyy-MM-dd
             */
            try {
                return LocalDate.parse(s)
                        .atStartOfDay(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli();

            } catch (Exception ignore) {
            }
        }

        return null;
    }

    private static boolean isTemplateFormatSupported(
            Map<String, Object> templateData,
            ApplicationConstants.ExportType exportType
    ) {
        Object formatTypeObj = templateData.get("formatType");
        if (!(formatTypeObj instanceof String formatType) || formatType.isBlank()) {
            return false;
        }

        Set<String> templateExtensions = Arrays.stream(formatType.split(ApplicationConstants.Symbol.COMMA.getValue()))
                .map(String::trim)
                .map(String::toLowerCase)
                .collect(Collectors.toSet());

        return exportType.getExtensions().stream()
                .map(String::toLowerCase)
                .anyMatch(templateExtensions::contains);
    }

    public Map<String, Object> getCompanyById(Long cid, String uid) {

        RestTemplate restTemplate = new RestTemplate();

        final HttpHeaders headers = new HttpHeaders();
        headers.set("uid", uid);
        headers.set("cid", String.valueOf(cid));
        headers.set("key", serviceKey);

        Map<String, Object> map = new HashMap<>();

        HttpEntity requestHttp = new HttpEntity<>(map, headers);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl + "/erp/company/get-by-currencyId");
        var responseType = new ParameterizedTypeReference<BaseResponse<Map<String, Object>>>() {
        };

        var response = restTemplate.exchange(builder.buildAndExpand().toUri(), HttpMethod.GET, requestHttp, responseType);
        var body = response.getBody();
        Map<String, Object> result = body.getData();

        return result;
    }

}