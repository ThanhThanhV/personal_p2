package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Client tra cứu thông tin danh mục hàng hóa (Master Data Catalog) dùng chung cho cả Kho (INV) và Mua hàng (PO).
 * Hỗ trợ tra cứu theo batch (tối đa 500 items/request theo giới hạn MD V2) và tự động nạp bảng quy đổi đơn vị tính.
 */
@Slf4j
@Component
public class MdCatalogClient {
    private final RestClient restClient;
    private final String url;
    private final String key;

    public MdCatalogClient(RestClient restClient,
                           @Value("${nspace.service.md.URL:nothing}") String url,
                           @Value("${nspace.service.md.key:nothing}") String key) {
        this.restClient = restClient;
        this.url = url;
        this.key = key;
    }

    /**
     * Tra cứu thông tin ItemDTO theo danh sách mã hàng hóa (kèm bảng quy đổi đơn vị).
     */
    public Map<String, ItemDTO> items(RequestContext context, Set<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return Collections.emptyMap();
        }
        List<String> requested = new ArrayList<>(codes);
        return IntStream.range(0, (requested.size() + 499) / 500)
                .mapToObj(index -> Set.copyOf(requested.subList(index * 500,
                        Math.min(requested.size(), (index + 1) * 500))))
                .map(batch -> itemBatch(context, batch))
                .flatMap(batch -> batch.entrySet().stream())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));
    }

    /**
     * Tra cứu danh sách ItemDTO từ MD V2 theo lô mã hàng.
     */
    public List<ItemDTO> itemLookup(RequestContext context, Set<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return Collections.emptyList();
        }
        return fetch(context, "/v2/item/lookup", Map.of("codes", codes),
                new ParameterizedTypeReference<BaseResponse<List<ItemDTO>>>() { });
    }

    /**
     * Tra cứu danh sách quy đổi đơn vị tính theo lô itemId.
     */
    public Map<Long, List<ItemExchangeDTO>> exchangesLookup(RequestContext context, Set<Long> itemIds) {
        if (itemIds == null || itemIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<ItemExchangeDTO> list = fetch(context, "/v2/item/exchanges/lookup", Map.of("itemIds", itemIds),
                new ParameterizedTypeReference<BaseResponse<List<ItemExchangeDTO>>>() { });
        if (list == null || list.isEmpty()) {
            return Collections.emptyMap();
        }
        return list.stream().filter(Objects::nonNull)
                .collect(Collectors.groupingBy(ItemExchangeDTO::getItemId));
    }

    private Map<String, ItemDTO> itemBatch(RequestContext context, Set<String> codes) {
        List<ItemDTO> items = itemLookup(context, codes);
        if (items == null || items.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> ids = items.stream().map(ItemDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, List<ItemExchangeDTO>> exchanges = exchangesLookup(context, ids);
        return items.stream().filter(Objects::nonNull)
                .peek(item -> item.setExchanges(exchanges.getOrDefault(item.getId(), List.of())))
                .collect(Collectors.toMap(ItemDTO::getCode, Function.identity(), (a, b) -> a));
    }

    private <T> T fetch(RequestContext context, String path, Object body,
                        ParameterizedTypeReference<BaseResponse<T>> type) {
        BaseResponse<T> response = restClient.post().uri(url.replaceAll("/+$", "") + path)
                .header("cid", context.getCompanyId().toString()).header("uid", context.getRequester())
                .header("key", key).header("Accept-Language", LocaleContextHolder.getLocale().toLanguageTag())
                .body(body).retrieve().body(type);
        if (response == null || !response.isSuccess() || response.getData() == null) {
            throw new BusinessException(response == null || response.getMessage() == null
                    ? MessageContext.getMessage("stock_limit.catalog_unavailable") : response.getMessage());
        }
        return response.getData();
    }
}
