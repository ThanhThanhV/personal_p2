package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.PrdMatIssueLineDTO;
import com.xdp.scm_inv.sdk.dto.PrdMatCommitmentDTO;
import com.xdp.scm_inv.sdk.dto.PrdProdCommitmentDTO;
import com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO;
import com.xdp.scm_inv.sdk.dto.QuantitySummaryDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.PrdMatCommitmentSearch;
import com.xdp.scm_inv.sdk.dto.search.PrdMatIssueSearch;
import com.xdp.scm_inv.sdk.dto.search.PrdProdCommitmentSearch;
import com.xdp.scm_inv.sdk.dto.search.PrdProdReceiptSearch;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;

@Service
public class SharedInvTransactionAPI extends XDPAbstractApiClient {

    @Value("${nspace.service.scm-inv.URL:nothing}")
    private String scmInvServiceURL;

    @Value("${nspace.service.scm-inv.key:nothing}")
    private String scmInvServiceKey;

    public SharedInvTransactionAPI(RestClient restClient) {
        super(restClient);
    }

    private HttpHeaders createHeader(RequestContext context) {
        return createDefaultHeaders(context, scmInvServiceKey);
    }

    public List<QuantitySummaryDTO> getQuantitySummary(RequestContext context, BasicSearch search) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/inv-transaction/get-quantity-summary")
                .toUriString();

        return exchangeList(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<PrdMatIssueLineDTO> getProductionMaterialIssues(
            RequestContext context,
            PrdMatIssueSearch search
    ) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/inv-transaction/production-material-issues")
                .toUriString();

        return exchangeList(url, HttpMethod.POST, search, createHeader(context), new ParameterizedTypeReference<>() {
                }, false
        );
    }

    public List<PrdMatCommitmentDTO> getProductionMaterialCommitments(
            RequestContext context,
            PrdMatCommitmentSearch search
    ) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/inv-transaction/production-material-commitments")
                .toUriString();

        // Commitment la rang buoc so luong cua MRP. Neu Inventory loi thi phai fail-closed,
        // khong duoc tra danh sach rong va tinh nham toan bo nhu cau la con kha dung.
        return exchangeList(url, HttpMethod.POST, search, createHeader(context),
                new ParameterizedTypeReference<>() {}, true);
    }

    public List<PrdProdCommitmentDTO> getProductionProductCommitments(
            RequestContext context,
            PrdProdCommitmentSearch search
    ) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/inv-transaction/production-product-commitments")
                .toUriString();

        // Day la rang buoc so luong cua GR-PROD, callback loi phai fail-closed.
        return exchangeList(url, HttpMethod.POST, search, createHeader(context),
                new ParameterizedTypeReference<>() {}, true);
    }

    public List<PrdProdReceiptLineDTO> getProductionProductReceipts(
            RequestContext context,
            PrdProdReceiptSearch search
    ) {
        String url = UriComponentsBuilder
                .fromUriString(this.scmInvServiceURL)
                .path("/inv-transaction/production-product-receipts")
                .toUriString();
        return exchangeList(url, HttpMethod.POST, search, createHeader(context),
                new ParameterizedTypeReference<>() {}, true);
    }

}
