package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotInventoryDTO;
import com.xdp.scm_inv.sdk.dto.search.LotSearch;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;

@Service
public class SharedLotAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:nothing}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedLotAPI(RestTemplateBuilder builder) {
        super(builder);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public List<LotInventoryDTO> getLotInventory(RequestContext context, LotSearch search) {
        String url = UriComponentsBuilder
                .fromHttpUrl(this.scmInvServiceURL)
                .path("/lot/lot-inventory")
                .toUriString();

        return exchange(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

}
