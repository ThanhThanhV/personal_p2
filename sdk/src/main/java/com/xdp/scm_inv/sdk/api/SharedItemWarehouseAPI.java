package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoExchangeDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Map;

@Service
public class SharedItemWarehouseAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:nothing}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedItemWarehouseAPI(RestClient restClient) {
        super(restClient);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    /**
     * Tra cứu tồn chính thức theo bộ lọc bucket, kèm số giữ SO/DO/GI hiện tại.
     * Có ngày thì số tồn lấy từ history, giữ hàng vẫn là hiện tại; khả dụng = tồn - giữ.
     */
    public ItemWarehouseAvailabilityResponse availability(
            RequestContext context,
            ItemWarehouseAvailabilityRequest request
    ) {
        String url = UriComponentsBuilder.fromUriString(scmInvServiceURL)
                .path("/item-warehouse/availability").toUriString();

        return exchange(url, HttpMethod.POST, request, createHeader(context), new ParameterizedTypeReference<>() {
        }, true);
    }

    public List<ItemWarehouseDTO> getListBy(RequestContext context, ItemWarehouseSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse/get-list-by")
                .toUriString();

        return exchangeList(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<ItemWarehouseDTO> getWarehouseAndStockUnits(RequestContext context, ItemWarehouseSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse/get-list/stock-unit")
                .toUriString();

        return exchangeList(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<String, ItemWarehouseDTO> getByMap(RequestContext context, ItemWarehouseSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse/get-by-map")
                .toUriString();

        return exchangeMap(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<Long, List<InfoMessageDTO>> processInventoryBySoTransaction(RequestContext context, TransactionRequest<?> request) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse/process-inventory/so-transaction")
                .toUriString();
        return exchangeMap(url, HttpMethod.POST, request, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<InfoExchangeDTO> getInfoExchange(RequestContext context, InfoExchangeDTO dto) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse/get-info-exchange")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, dto, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<InfoExchangeDTO> getInfoExchanges(RequestContext context, List<InfoExchangeDTO> DTOs) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse/get-info-exchanges")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, DTOs, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<InfoExchangeDTO> getInfoExchangesBySearch(RequestContext context, ItemWarehouseSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse/get-info-exchanges/by-search")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<InfoExchangeDTO> getInfoExchangesByCodes(RequestContext context, ItemWarehouseSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse/get-info-exchanges/by-codes")
                .toUriString();
        return exchange(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<InfoExchangeDTO> getInfoExchangesByIds(RequestContext context, ItemWarehouseSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse/get-info-exchanges/by-ids")
                .toUriString();
        return exchange(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

}
