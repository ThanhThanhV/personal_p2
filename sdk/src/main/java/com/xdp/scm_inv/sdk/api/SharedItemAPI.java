package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.lang3.ObjectUtils;

@Service
public class SharedItemAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedItemAPI(RestClient restClient) {
        super(restClient);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public List<ItemDTO> getByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item/get-by-ids")
                .toUriString();
        return exchange(url, HttpMethod.POST, ids, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<ItemDTO> findByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item/find-by-ids")
                .toUriString();
        return exchange(url, HttpMethod.POST, ids, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<Long, ItemDTO> findMapByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item/find-map-by-ids")
                .toUriString();
        return exchange(url, HttpMethod.POST, ids, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<Long, ItemDTO> getMapByIds(RequestContext context, Set<Long> ids) {
        return findMapByIds(context, ids);
    }

    public List<ItemDTO> getByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item/get-by-codes")
                .toUriString();
        return exchange(url, HttpMethod.POST, codes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<ItemDTO> findByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item/find-by-codes")
                .toUriString();
        return exchange(url, HttpMethod.POST, codes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<String, ItemDTO> findMapByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item/find-map-by-codes")
                .toUriString();
        return exchange(url, HttpMethod.POST, codes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<String, ItemDTO> getMapByCodes(RequestContext context, Set<String> codes) {
        return findMapByCodes(context, codes);
    }

    public List<ItemDTO> getItemWithInfoExchanges(RequestContext context, ItemSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item/get-with-info-exchanges")
                .toUriString();
        return exchange(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<ItemDTO> getByBase(RequestContext context, Map<String, Object> params) {
        String url = UriComponentsBuilder.fromUriString(this.scmInvServiceURL).path("/item/list-base").toUriString();
        return exchange(url, HttpMethod.POST, params, createHeader(context), new ParameterizedTypeReference<>() {
        }, false);
    }

    public List<Map<String, Object>> getItemSiteSuggestByCodes(RequestContext context, ItemSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item/site-suggest/by-codes")
                .toUriString();
        return exchange(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

}

