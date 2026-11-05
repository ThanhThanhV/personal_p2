package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared API for Item Exchange operations and unit conversions.
 */
@Service
@Deprecated(forRemoval = true)
public class SharedItemExchangeAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedItemExchangeAPI(RestClient restClient) {
        super(restClient);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public List<ItemExchangeDTO> getByItemIds(RequestContext context, Set<Long> itemIds) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/exchange/get-by-item-ids")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, itemIds, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<ItemExchangeDTO> findByItemIds(RequestContext context, Set<Long> itemIds) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/exchange/find-by-item-ids")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, itemIds, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<Long, List<ItemExchangeDTO>> findMapByItemIds(RequestContext context, Set<Long> itemIds) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/exchange/find-map-by-item-ids")
                .toUriString();
        return exchangeMap(url, HttpMethod.POST, itemIds, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<Long, List<ItemExchangeDTO>> getMapByItemIds(RequestContext context, Set<Long> itemIds) {
        return findMapByItemIds(context, itemIds);
    }

    public List<ItemExchangeDTO> getByItemCodes(RequestContext context, Set<String> itemCodes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/exchange/get-by-item-codes")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, itemCodes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<ItemExchangeDTO> findByItemCodes(RequestContext context, Set<String> itemCodes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/exchange/find-by-item-codes")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, itemCodes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<String, List<ItemExchangeDTO>> findMapByItemCodes(RequestContext context, Set<String> itemCodes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/exchange/find-map-by-item-codes")
                .toUriString();
        return exchangeMap(url, HttpMethod.POST, itemCodes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<String, List<ItemExchangeDTO>> getMapByItemCodes(RequestContext context, Set<String> itemCodes) {
        return findMapByItemCodes(context, itemCodes);
    }

    public Map<String, Object> convertQuantity(RequestContext context, String itemCode, String fromUnit, String toUnit, BigDecimal quantity) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/exchange/convert")
                .toUriString();
        Map<String, Object> body = new HashMap<>();
        body.put("itemCode", itemCode);
        body.put("fromUnit", fromUnit);
        body.put("toUnit", toUnit);
        body.put("quantity", quantity);
        return exchangeMap(url, HttpMethod.POST, body, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<String, BigDecimal> convertToAllUnits(RequestContext context, String itemCode, BigDecimal quantity, String fromUnit) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/exchange/convert-to-all")
                .toUriString();
        Map<String, Object> body = new HashMap<>();
        body.put("itemCode", itemCode);
        body.put("fromUnit", fromUnit);
        body.put("quantity", quantity);
        return exchangeMap(url, HttpMethod.POST, body, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

}
