package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.WarehouseDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Deprecated(forRemoval = true)
public class SharedWarehouseAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedWarehouseAPI(RestClient restClient) {
        super(restClient);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public List<WarehouseDTO> getByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/warehouse/get-by-ids")
                .toUriString();

        return exchangeList(
                url,
                HttpMethod.POST,
                ids,
                createHeader(context),
                new ParameterizedTypeReference<>() {
                },
                false
        );
    }

    public List<WarehouseDTO> findByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/warehouse/find-by-ids")
                .toUriString();

        return exchangeList(
                url,
                HttpMethod.POST,
                ids,
                createHeader(context),
                new ParameterizedTypeReference<>() {
                },
                false
        );
    }

    public Map<Long, WarehouseDTO> findMapByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/warehouse/find-map-by-ids")
                .toUriString();

        return exchangeMap(
                url,
                HttpMethod.POST,
                ids,
                createHeader(context),
                new ParameterizedTypeReference<>() {
                },
                false
        );
    }

    public Map<Long, WarehouseDTO> getMapByIds(RequestContext context, Set<Long> ids) {
        return findMapByIds(context, ids);
    }

    public List<WarehouseDTO> getByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/warehouse/get-by-codes")
                .toUriString();

        return exchangeList(
                url,
                HttpMethod.POST,
                codes,
                createHeader(context),
                new ParameterizedTypeReference<>() {
                },
                false
        );
    }

    public List<WarehouseDTO> findByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/warehouse/find-by-codes")
                .toUriString();

        return exchangeList(
                url,
                HttpMethod.POST,
                codes,
                createHeader(context),
                new ParameterizedTypeReference<>() {
                },
                false
        );
    }

    public Map<String, WarehouseDTO> findMapByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/warehouse/find-map-by-codes")
                .toUriString();

        return exchangeMap(
                url,
                HttpMethod.POST,
                codes,
                createHeader(context),
                new ParameterizedTypeReference<>() {
                },
                false
        );
    }

    public Map<String, WarehouseDTO> getMapByCodes(RequestContext context, Set<String> codes) {
        return findMapByCodes(context, codes);
    }

    public List<WarehouseDTO> getBySiteIds(RequestContext context, Set<Long> siteIds) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/warehouse/get-by-site-ids")
                .toUriString();

        return exchangeList(
                url,
                HttpMethod.POST,
                siteIds,
                createHeader(context),
                new ParameterizedTypeReference<>() {
                },
                false
        );
    }

}
