package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemPackagingDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Set;

/**
 * API nội bộ cung cấp dữ liệu ItemPackaging cho cache client.
 */
@Service
@Deprecated(forRemoval = true)
public class SharedItemPackagingAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedItemPackagingAPI(RestClient restClient) {
        super(restClient);
    }

    public List<ItemPackagingDTO> getByIds(RequestContext context, Set<Long> ids) {
        String url = UriComponentsBuilder
                .fromUriString(scmInvServiceURL)
                .path("/item-packaging/get-by-ids")
                .toUriString();

        return exchangeList(
                url,
                HttpMethod.POST,
                ids,
                createDefaultHeaders(context, scmInvServiceKey),
                new ParameterizedTypeReference<>() {
                },
                false
        );
    }

    public List<ItemPackagingDTO> findActiveByBarcodes(
            RequestContext context,
            Set<String> barcodes
    ) {
        String url = UriComponentsBuilder
                .fromUriString(scmInvServiceURL)
                .path("/item-packaging/find-active-by-barcodes")
                .toUriString();

        return exchangeList(
                url,
                HttpMethod.POST,
                barcodes,
                createDefaultHeaders(context, scmInvServiceKey),
                new ParameterizedTypeReference<>() {
                },
                false
        );
    }
}
