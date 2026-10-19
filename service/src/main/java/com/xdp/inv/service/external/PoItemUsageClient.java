package com.xdp.inv.service.external;

import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_po.sdk.api.XDPAbstractApiClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Goi PO bang co che service URL/key hien co, chi trao doi ma hang hoa.
 * Khong doc schema PO va khong cache ket qua de kiem tra sat lan cap nhat Item.
 */
@Service
@RegisterReflectionForBinding(PoItemUsageClient.UsageDetails.class)
public class PoItemUsageClient extends XDPAbstractApiClient {
    public static final Set<String> SOURCES = Set.of(
            "PR", "PO", "GR", "PRICE_LIST", "ITEM_PRICE_BANK", "REF_USAGE", "QUOTATION");
    private static final Set<String> DOCUMENT_SOURCES = Set.of("PR", "PO", "GR", "QUOTATION");
    private static final Set<Integer> DOCUMENT_STATUSES = Set.of(ApplicationConstants.STATUS_APPROVED,
            ApplicationConstants.STATUS_PENDING, ApplicationConstants.STATUS_NEW);

    public record UsageDetails(Map<String, Boolean> sources, String documentCode, Integer documentStatus) {
    }

    @Value("${nspace.service.scm-po.URL:nothing}")
    private String serviceUrl;

    @Value("${nspace.service.scm-po.key:nothing}")
    private String serviceKey;

    public PoItemUsageClient(RestClient restClient) {
        super(restClient);
    }

    public Map<String, Boolean> checkUsage(RequestContext context, String itemCode) {
        String url = UriComponentsBuilder.fromUriString(serviceUrl)
                .path("/item-usage/check")
                .queryParam("itemCode", itemCode)
                .build()
                .encode()
                .toUriString();
        Map<String, Boolean> result = exchange(url, HttpMethod.GET, null,
                createDefaultHeaders(context, serviceKey),
                new ParameterizedTypeReference<BaseResponse<Map<String, Boolean>>>() {
                }, true);
        // Can du ca bay nguon va boolean thuc. Endpoint cu/response thieu/null
        // khong phai bang chung chua phat sinh giao dich nen phai dung doi don vi.
        if (result == null || !result.keySet().equals(SOURCES)
                || result.values().stream().anyMatch(value -> value == null)) {
            throw new BusinessException(ValidationCode.item_unit_usage_check_failed);
        }
        return Map.copyOf(result);
    }

    public List<Map<String, Object>> getGrTransactionHeader(
            RequestContext context, Long id) {

        if (id == null) {
            throw new BusinessException(ValidationCode.data_not_found);
        }

        String url = UriComponentsBuilder.fromUriString(serviceUrl)
                .path("/gr-transaction/header/{id}")
                .buildAndExpand(id)
                .encode()
                .toUriString();

        List<Map<String, Object>> result = exchange(
                url,
                HttpMethod.GET,
                null,
                createDefaultHeaders(context, serviceKey),
                new ParameterizedTypeReference<BaseResponse<List<Map<String, Object>>>>() {},
                true
        );

        if (result == null) {
            throw new BusinessException(ValidationCode.data_not_found);
        }

        return result;
    }

    public Long searchGrHeaderId(RequestContext context, String code) {
        if (code == null || code.isBlank()) {
            return null;
        }

        String url = UriComponentsBuilder.fromUriString(serviceUrl)
                .path("/gr-header/search")
                .queryParam("page", 0)
                .queryParam("size", 20)
                .build()
                .encode()
                .toUriString();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("keyword", code);
        payload.put("status", -1);

        Map<String, Object> response = exchange(
                url,
                HttpMethod.POST,
                payload,
                createDefaultHeaders(context, serviceKey),
                new ParameterizedTypeReference<BaseResponse<Map<String, Object>>>() {},
                true
        );

        if (response == null) {
            return null;
        }

        Object contentObj = response.get("content");
        if (!(contentObj instanceof List<?> content) || content.isEmpty()) {
            return null;
        }

        Object first = content.get(0);
        if (!(first instanceof Map<?, ?> firstItem)) {
            return null;
        }

        Object id = firstItem.get("id");
        if (id == null) {
            return null;
        }

        return Long.valueOf(id.toString());
    }

    public Map<String, Map<String, Boolean>> checkUsageBatch(RequestContext context, Set<String> itemCodes) {
        if (itemCodes.isEmpty()) {
            return Map.of();
        }
        if (itemCodes.size() > 1000) {
            throw new BusinessException(ValidationCode.item_unit_usage_batch_limit);
        }
        String url = UriComponentsBuilder.fromUriString(serviceUrl)
                .path("/item-usage/check-batch").build().encode().toUriString();
        Map<String, Map<String, Boolean>> response = exchange(url, HttpMethod.POST, itemCodes,
                createDefaultHeaders(context, serviceKey),
                new ParameterizedTypeReference<BaseResponse<Map<String, Map<String, Boolean>>>>() {
                }, true);
        // Khong fallback GET tung Item: response thieu mot ma/bay nguon phai loi,
        // tranh vua mat kiem tra vua tao N request khi import nhieu hang.
        if (response == null || !response.keySet().equals(itemCodes)) {
            throw new BusinessException(ValidationCode.item_unit_usage_check_failed);
        }
        Map<String, Map<String, Boolean>> result = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Boolean>> entry : response.entrySet()) {
            Map<String, Boolean> sources = entry.getValue();
            if (sources == null || !sources.keySet().equals(SOURCES)
                    || sources.values().stream().anyMatch(value -> value == null)) {
                throw new BusinessException(ValidationCode.item_unit_usage_check_failed);
            }
            result.put(entry.getKey(), Map.copyOf(sources));
        }
        return Map.copyOf(result);
    }

    /** Ngung su dung lay chi tiet phieu trong mot HTTP batch; khong fallback tung Item. */
    public Map<String, UsageDetails> checkUsageDetailsBatch(RequestContext context, Set<String> itemCodes) {
        if (itemCodes.isEmpty()) {
            return Map.of();
        }
        if (itemCodes.size() > 1000) {
            throw new BusinessException(ValidationCode.item_unit_usage_batch_limit);
        }
        String url = UriComponentsBuilder.fromUriString(serviceUrl)
                .path("/item-usage/check-details-batch").build().encode().toUriString();
        Map<String, UsageDetails> response = exchange(url, HttpMethod.POST, itemCodes,
                createDefaultHeaders(context, serviceKey),
                new ParameterizedTypeReference<BaseResponse<Map<String, UsageDetails>>>() {
                }, true);
        if (response == null || !response.keySet().equals(itemCodes)) {
            throw new BusinessException(ValidationCode.item_unit_usage_check_failed);
        }
        for (UsageDetails usage : response.values()) {
            if (usage == null || usage.sources() == null || !usage.sources().keySet().equals(SOURCES)
                    || usage.sources().values().stream().anyMatch(value -> value == null)
                    || (usage.documentCode() == null) != (usage.documentStatus() == null)
                    || (usage.documentCode() != null && (usage.documentCode().isBlank()
                            || !DOCUMENT_STATUSES.contains(usage.documentStatus())))
                    || (usage.documentCode() != null) != DOCUMENT_SOURCES.stream()
                            .anyMatch(source -> usage.sources().get(source))) {
                throw new BusinessException(ValidationCode.item_unit_usage_check_failed);
            }
        }
        return Map.copyOf(response);
    }
}
