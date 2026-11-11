package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.client.RestClient;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Set;

@Service
@Deprecated(forRemoval = true)
public class SharedCategoryAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedCategoryAPI(RestClient restClient) {
        super(restClient);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public List<CategoryDetailsDTO> getByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/category/get-by-ids")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, ids, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<CategoryDetailsDTO> getByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/category/get-by-codes")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, codes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<CategoryDetailsDTO> getByCompositeKeys(RequestContext context, Set<String> compositeKeys) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/category/get-by-composite-keys")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, compositeKeys, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

}
