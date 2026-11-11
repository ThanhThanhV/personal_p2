package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.SiteDTO;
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
public class SharedSiteAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedSiteAPI(RestClient restClient) {
        super(restClient);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public List<SiteDTO> getByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/site/get-by-ids")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, ids, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<SiteDTO> findByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/site/find-by-ids")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, ids, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<Long, SiteDTO> findMapByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/site/find-map-by-ids")
                .toUriString();
        return exchangeMap(url, HttpMethod.POST, ids, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<Long, SiteDTO> getMapByIds(RequestContext context, Set<Long> ids) {
        return findMapByIds(context, ids);
    }

    public List<SiteDTO> getByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/site/get-by-codes")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, codes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<SiteDTO> findByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/site/find-by-codes")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, codes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<String, SiteDTO> findMapByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/site/find-map-by-codes")
                .toUriString();
        return exchangeMap(url, HttpMethod.POST, codes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public Map<String, SiteDTO> getMapByCodes(RequestContext context, Set<String> codes) {
        return findMapByCodes(context, codes);
    }

    /**
     * Check role of current user on given siteIds.
     * Returns map of siteId → role ("admin"/"member").
     * Throws exception from scm-inv-service if user has no role on any site.
     */
    public Map<Long, String> checkSiteRole(RequestContext context, Set<Long> siteIds) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/site/check-role")
                .toUriString();
        return exchangeMap(url, HttpMethod.POST, siteIds, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

}
