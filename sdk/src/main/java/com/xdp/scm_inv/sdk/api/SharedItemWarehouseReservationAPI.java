package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;

@Service
public class SharedItemWarehouseReservationAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:nothing}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedItemWarehouseReservationAPI(RestTemplateBuilder builder) {
        super(builder);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public void processSO(RequestContext context, String policy, List<BaseTransactionDTO> DTOs) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .pathSegment("item-warehouse-reservation", "process", "so", policy)
                .toUriString();

        exchange(url, HttpMethod.POST, DTOs, createHeader(context), new ParameterizedTypeReference<>() {
        }, false);
    }

    public void processCancelSO(RequestContext context, String policy, List<BaseTransactionDTO> DTOs) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .pathSegment("item-warehouse-reservation", "process-cancel", "so", policy)
                .toUriString();

        exchange(url, HttpMethod.POST, DTOs, createHeader(context), new ParameterizedTypeReference<>() {
        }, false);
    }

    public void processDO(RequestContext context, List<BaseTransactionDTO> DTOs) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse-reservation/process/do")
                .toUriString();

        exchange(url, HttpMethod.POST, DTOs, createHeader(context), new ParameterizedTypeReference<>() {
        }, false);
    }

    public void processCancelDO(RequestContext context, List<BaseTransactionDTO> DTOs) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/item-warehouse-reservation/process-cancel/do")
                .toUriString();

        exchange(url, HttpMethod.POST, DTOs, createHeader(context), new ParameterizedTypeReference<>() {
        }, false);
    }

}
