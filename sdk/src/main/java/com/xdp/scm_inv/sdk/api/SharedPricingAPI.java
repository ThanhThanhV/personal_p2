package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.BaseResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.MaterialCostingStatusDTO;
import com.xdp.scm_inv.sdk.dto.search.ActualUnitCostSearch;
import com.xdp.scm_inv.sdk.dto.search.MaterialCostingStatusSearch;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;

/**
 * Bien gioi voi tinh nang "Tinh gia xuat kho theo ky" (Periodic Pricing / binh quan gia quyen
 * thang) cua scm-inv-service - dung cho MaterialCostingGateway (gate B3.1 + 621 KH) ben cum Gia
 * thanh mrp-service. Doi xung SharedInvHeaderAPI nhung goi sang controller Pricing thay vi InvHeader.
 */
@Service
public class SharedPricingAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:nothing}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedPricingAPI(RestClient restClient) {
        super(restClient);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public MaterialCostingStatusDTO getMaterialCostingStatus(RequestContext context, MaterialCostingStatusSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/pricing-integration/material-costing-status")
                .toUriString();

        return exchange(url, HttpMethod.POST, search, createHeader(context),
                new ParameterizedTypeReference<BaseResponse<MaterialCostingStatusDTO>>() {
                }, false
        );
    }

    public BigDecimal getActualUnitCost(RequestContext context, ActualUnitCostSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/pricing-integration/actual-unit-cost")
                .toUriString();

        return exchange(url, HttpMethod.POST, search, createHeader(context),
                new ParameterizedTypeReference<BaseResponse<BigDecimal>>() {
                }, false
        );
    }
}
