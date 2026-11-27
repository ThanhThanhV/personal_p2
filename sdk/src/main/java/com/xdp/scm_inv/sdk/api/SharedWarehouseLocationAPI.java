package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Set;

@Service
@Deprecated(forRemoval = true)
public class SharedWarehouseLocationAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedWarehouseLocationAPI(RestClient restClient) {
        super(restClient);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public List<WarehouseLocationDTO> getByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/warehouse-location/get-by-ids")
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

    public List<WarehouseLocationDTO> getByCodes(RequestContext context, Set<String> codes) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/warehouse-location/get-by-codes")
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
}
