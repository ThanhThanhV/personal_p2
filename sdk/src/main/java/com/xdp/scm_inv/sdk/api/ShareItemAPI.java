package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;

@Service
public class ShareItemAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:nothing}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public ShareItemAPI(RestTemplateBuilder builder) {
        super(builder);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public List<ItemDTO> getByIds(RequestContext context, List<Long> ids) {
        String url = UriComponentsBuilder
                .fromHttpUrl(this.scmInvServiceURL)
                .path("/item/get-by-ids")
                .toUriString();

        return exchange(url, HttpMethod.POST, ids, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

}
