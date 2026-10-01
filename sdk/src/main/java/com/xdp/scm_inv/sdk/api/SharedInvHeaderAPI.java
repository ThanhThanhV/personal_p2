package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.GiProdIssueLineDTO;
import com.xdp.scm_inv.sdk.dto.GrProdReceiptLineDTO;
import com.xdp.scm_inv.sdk.dto.SoldQuantityLineDTO;
import com.xdp.scm_inv.sdk.dto.search.GiProdIssueSearch;
import com.xdp.scm_inv.sdk.dto.search.GrProdReceiptSearch;
import com.xdp.scm_inv.sdk.dto.search.SoldQuantitySearch;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;


@Service
public class SharedInvHeaderAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:nothing}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedInvHeaderAPI(RestClient restClient) {
        super(restClient);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    @Deprecated(since = "2026-09", forRemoval = true)
    public List<GrProdReceiptLineDTO> getGrProdReceipts(RequestContext context, GrProdReceiptSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/inv-header/gr-prod-receipts")
                .toUriString();

        return exchangeList(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    @Deprecated(since = "2026-09", forRemoval = true)
    public List<GiProdIssueLineDTO> getGiProdIssues(RequestContext context, GiProdIssueSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/inv-header/gi-prod-issues")
                .toUriString();

        return exchangeList(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<SoldQuantityLineDTO> getSoldQuantities(RequestContext context, SoldQuantitySearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/inv-header/sold-quantities")
                .toUriString();

        return exchangeList(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

}
