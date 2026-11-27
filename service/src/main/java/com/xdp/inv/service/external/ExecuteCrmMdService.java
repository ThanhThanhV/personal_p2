package com.xdp.inv.service.external;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.scm.VendorDTO;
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
public class ExecuteCrmMdService extends AbstractExternalService {

    @Value("${nspace.service.md.URL:nothing}")
    private String baseUrl;

    @Value("${nspace.service.md.key:nothing}")
    private String serviceKey;

    public ExecuteCrmMdService(RedissonClient redissonClient) {
        super(redissonClient);
    }

    @Override
    protected String serviceName() {
        return "MD-CRM-SERVICE";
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
        VENDOR("CRM_VENDOR", "/scm/vendor/list");

        private final String key;
        private final String path;

        MdContextPath(String key, String path) {
            this.key = key;
            this.path = path;
        }

    }

    public Map<String, VendorDTO> getVendorByMap(RequestContext context, Set<String> codes) {
        MdContextPath api = MdContextPath.VENDOR;

        Map<String, VendorDTO> result = new HashMap<>();
        List<String> missingCodes = new ArrayList<>();

        for (String code : codes) {
            Object cached = getFromCache(context, api.getKey(), code);

            // CRM_VENDOR is shared with PO; only reuse the canonical MD DTO.
            // Legacy INV DTOs or untyped cache entries are refreshed from MD.
            if (cached instanceof VendorDTO vendor) {
                result.put(code, vendor);
            } else {
                missingCodes.add(code);
            }
        }

        if (ObjectUtils.isNotEmpty(missingCodes)) {
            String url = UriComponentsBuilder
                    .fromUriString(serviceBaseUrl())
                    .path(api.getPath())
                    .build()
                    .toUriString();

            List<VendorDTO> fetched = fetch(context, url, HttpMethod.GET, null,
                    new ParameterizedTypeReference<>() {
                    }
            );

            if (ObjectUtils.isNotEmpty(fetched)) {
                fetched.forEach(data -> {
                    String key = data.getCode();
                    putToCache(context, api.getKey(), key, data);
                    result.put(key, data);
                });
            }
        }

        return result;
    }

}
