package com.xdp.scm_inv.sdk.api;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.GiProdIssueLineDTO;
import com.xdp.scm_inv.sdk.dto.GrProdReceiptLineDTO;
import com.xdp.scm_inv.sdk.dto.ProductionCostUpdateResult;
import com.xdp.scm_inv.sdk.dto.SoldQuantityLineDTO;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.dto.search.GiProdIssueSearch;
import com.xdp.scm_inv.sdk.dto.search.GrProdReceiptSearch;
import com.xdp.scm_inv.sdk.dto.search.SoldQuantitySearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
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

    /**
     * Bổ sung giá GR-PROD theo lô trong một HTTP request và một transaction phía Inventory.
     * refType tùy chọn; Inventory tự tìm theo phiếu/refId/LSX, từ chối nếu còn nhiều loại nguồn phù hợp.
     * Sửa giá chưa có và tiền Nợ/Có actual; gửi lại cùng giá có thể bổ sung accounting thiếu từ bản API cũ.
     * Cả giá và kế toán đã đúng thì no-op. Không tính WAC hoặc đồng bộ GL.
     */
    public List<ProductionCostUpdateResult> updateProductionCosts(
            RequestContext context, List<ProductionCostUpdateRequest> requests) {
        String url = UriComponentsBuilder.fromUriString(this.scmInvServiceURL)
                .path("/inv-header/production-costs")
                .toUriString();

        List<ProductionCostUpdateResult> results = exchangeList(url, HttpMethod.POST, requests, createHeader(context),
                new ParameterizedTypeReference<>() {
                }, true);
        // Lệnh ghi không được nuốt HTTP/lỗi envelope thành mảng rỗng khiến MRP hiểu là đã cập nhật thành công.
        if (results.isEmpty()) {
            throw new BusinessException(ValidationCode.data_error_when_call_service);
        }
        return results;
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
