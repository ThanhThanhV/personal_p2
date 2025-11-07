package com.xdp.scm_inv.sdk.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.List;

@Slf4j
public abstract class XDPAbstractApiClient {

    protected final RestTemplate restTemplate;

    protected XDPAbstractApiClient(RestTemplateBuilder builder) {
        this.restTemplate = builder.build();
    }

    protected HttpHeaders createDefaultHeaders(RequestContext context, String key) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("cid", String.valueOf(context.getCompanyId()));
        headers.set("uid", ObjectUtils.isEmpty(context.getRequester()) ? "system" : context.getRequester());
        headers.set("key", key);
        headers.setAcceptLanguageAsLocales(List.of(LocaleContextHolder.getLocale()));
        return headers;
    }

    protected String getServiceName() {
        return "XDP Abstract API Client";
    }

    protected <T> T exchange(
            String url,
            HttpMethod method,
            Object body,
            HttpHeaders headers,
            ParameterizedTypeReference<BaseResponse<T>> typeRef,
            boolean isThrow
    ) {
        try {
            HttpEntity<?> entity = (ObjectUtils.isNotEmpty(body))
                    ? new HttpEntity<>(body, headers)
                    : new HttpEntity<>(headers);

            ResponseEntity<BaseResponse<T>> response = restTemplate.exchange(url, method, entity, typeRef);
            BaseResponse<T> base = response.getBody();

            if (ObjectUtils.isEmpty(base) || ObjectUtils.isEmpty(base.getData())) {
                if (isThrow) {
                    throw new BusinessException("1997");
                }
                return null;
            }
            return base.getData();
        } catch (Exception e) {
            logError(url, e);
            if (isThrow) {
                throw new RuntimeException(getErrorMessage(e.getMessage()), e);
            }
            return null;
        }
    }

    protected <T> List<T> exchangeList(
            String url,
            HttpMethod method,
            Object body,
            HttpHeaders headers,
            ParameterizedTypeReference<BaseResponse<List<T>>> typeRef,
            boolean isThrow
    ) {
        try {
            HttpEntity<?> entity = (ObjectUtils.isNotEmpty(body))
                    ? new HttpEntity<>(body, headers)
                    : new HttpEntity<>(headers);

            ResponseEntity<BaseResponse<List<T>>> response = restTemplate.exchange(url, method, entity, typeRef);
            BaseResponse<List<T>> base = response.getBody();

            if (ObjectUtils.isEmpty(base) || CollectionUtils.isEmpty(base.getData())) {
                return Collections.emptyList();
            }
            return base.getData();
        } catch (Exception e) {
            logError(url, e);
            if (isThrow) {
                throw new RuntimeException(getErrorMessage(e.getMessage()), e);
            }
            return Collections.emptyList();
        }
    }

    protected void logError(String url, Exception e) {
        LoggerFactory.getLogger(this.getClass()).error("---> [{}] ---> Call API: [{}], Message Error: [{}]", getServiceName(), url, e.getMessage(), e);
    }

    protected String getErrorMessage(String message) {
        String errorMessage = message;

        int startIndex = message.indexOf("{");
        int endIndex = message.lastIndexOf("}") + 1;

        if (startIndex != -1) {
            String jsonString = message.substring(startIndex, endIndex);

            try {
                ObjectMapper objectMapper = new ObjectMapper();
                JsonNode jsonNode = objectMapper.readTree(jsonString);
                errorMessage = jsonNode.get("message").asText();
            } catch (Exception ex) {
                log.error("---> Error parsing JSON message: {}", ex.getMessage());
            }
        } else {
            log.error("Không tìm thấy phần JSON trong chuỗi.");
        }

        return errorMessage;
    }

}
