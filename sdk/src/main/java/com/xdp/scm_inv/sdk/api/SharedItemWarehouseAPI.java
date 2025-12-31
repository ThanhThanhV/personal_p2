package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoExchangeDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Map;

@Service
public class SharedItemWarehouseAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:nothing}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedItemWarehouseAPI(RestTemplateBuilder builder) {
        super(builder);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public Map<Long, List<InfoMessageDTO>> processInventoryBySoTransaction(RequestContext context, TransactionRequest<?> request) {
        String url = UriComponentsBuilder
                .fromHttpUrl(this.scmInvServiceURL)
                .path("/item-warehouse/process-inventory/so-transaction")
                .toUriString();
        return exchange(url, HttpMethod.POST, request, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<InfoExchangeDTO> getInfoExchange(RequestContext context, InfoExchangeDTO dto) {
        String url = UriComponentsBuilder
                .fromHttpUrl(this.scmInvServiceURL)
                .path("/item-warehouse/get-info-exchange")
                .toUriString();
        return exchange(url, HttpMethod.POST, dto, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<InfoExchangeDTO> getInfoExchanges(RequestContext context, List<InfoExchangeDTO> DTOs) {
        String url = UriComponentsBuilder
                .fromHttpUrl(this.scmInvServiceURL)
                .path("/item-warehouse/get-info-exchanges")
                .toUriString();
        return exchange(url, HttpMethod.POST, DTOs, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

}
