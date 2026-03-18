package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.CategoryDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Set;

@Service
public class SharedCategoryAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedCategoryAPI(RestTemplateBuilder builder) {
        super(builder);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public List<CategoryDTO> getByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromHttpUrl(this.scmInvServiceURL)
                .path("/category/get-by-ids")
                .toUriString();
        return exchange(url, HttpMethod.POST, ids, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<CategoryDTO> getByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromHttpUrl(this.scmInvServiceURL)
                .path("/category/get-by-codes")
                .toUriString();
        return exchange(url, HttpMethod.POST, codes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<CategoryDTO> findByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromHttpUrl(this.scmInvServiceURL)
                .path("/category/find-by-codes")
                .toUriString();
        return exchange(url, HttpMethod.POST, codes, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

}
