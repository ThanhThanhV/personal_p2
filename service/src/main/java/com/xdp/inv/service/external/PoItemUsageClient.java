package com.xdp.inv.service.external;

import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_po.sdk.api.XDPAbstractApiClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.Set;
import java.util.LinkedHashMap;

/**
 * Gọi PO bằng cơ chế service URL/key hiện có, chỉ trao đổi mã hàng hóa.
 * Không đọc schema PO và không cache kết quả để kiểm tra sát lần cập nhật Item.
 */
@Service
public class PoItemUsageClient extends XDPAbstractApiClient {
    public static final Set<String> SOURCES = Set.of(
            "PR", "PO", "GR", "PRICE_LIST", "ITEM_PRICE_BANK", "REF_USAGE");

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
        // Cần đủ cả sáu nguồn và boolean thực. Endpoint cũ/response thiếu/null
        // không phải bằng chứng chưa phát sinh giao dịch nên phải dừng đổi đơn vị.
        if (result == null || !result.keySet().equals(SOURCES)
                || result.values().stream().anyMatch(value -> value == null)) {
            throw new BusinessException(ValidationCode.item_unit_usage_check_failed);
        }
        return Map.copyOf(result);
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
        // Không fallback GET từng Item: response thiếu một mã/sáu nguồn phải lỗi,
        // tránh vừa mất kiểm tra vừa tạo N request khi import nhiều hàng.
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
}
