package com.xdp.inv.report.goods_issue.service;

import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportRequest;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportResponse;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportHeader;
import com.xdp.inv.report.goods_issue.repository.GoodsIssueReportRepository;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

// Bảng kê xuất: GI/ADJ-OUT/TRANSFER SOURCE; GI-RET chỉ khi includeReturns=true.
// Phân trang phiếu trước, lấy đủ transaction/lô; gom tiền lô và hạch toán riêng.
// Ví dụ lô xuất quantity=3, unit_cost=120, unit_cost_at_time=100; ba giá trị tiền khác nhau:
// amount=3×120=360; inventoryAmount=3×100=300; costVarianceAmount=360-300=60.
// DOCUMENT-CANCEL trả lượng -3, tiền -360/-300, chênh lệch -60; không cộng thêm 60 vào tiền 360.
// LSX/ref từ transaction; adjustmentType nhận diện điều chỉnh giảm; đối soát sai số 0,000001.
@Service
@RequiredArgsConstructor
public class GoodsIssueReportService {
    private static final Set<String> ISSUE_TRANSACTIONS = Set.of("GI", "ADJ-OUT", "TRANSFER");
    private static final int MAX_PAGE_SIZE = 50;
    private final GoodsIssueReportRepository repository;

    // Kiểm tra company, kỳ và paging; chuẩn hóa loại xuất và includeReturns. Repository phân trang phiếu rồi
    // trả đủ transaction/lô/tham chiếu và kết quả đối soát.
    @Transactional(readOnly = true)
    public GoodsIssueReportResponse search(
            RequestContext context, GoodsIssueReportRequest request, int page, int size) {
        Long companyId = companyId(context);
        validatePaging(page, size);
        GoodsIssueReportRequest criteria = normalize(request);
        validatePeriod(criteria);
        var dataset = repository.searchHeaders(companyId, criteria, page, size);
        long totalPages =
                dataset.totalElements() == 0 ? 0 : (dataset.totalElements() + size - 1) / size;
        return new GoodsIssueReportResponse(
                dataset.rows(),
                page,
                size,
                dataset.totalElements(),
                totalPages
        );
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    @Transactional(readOnly = true)
    public List<GoodsIssueReportHeader> export(
            RequestContext context, GoodsIssueReportRequest request) {
        Long companyId = companyId(context);
        GoodsIssueReportRequest criteria = normalize(request);
        validatePeriod(criteria);
        return repository.searchHeaders(companyId, criteria, 0, Integer.MAX_VALUE).rows();
    }

    private GoodsIssueReportRequest normalize(GoodsIssueReportRequest request) {
        GoodsIssueReportRequest criteria =
                request == null ? new GoodsIssueReportRequest() : request;
        List<String> transactions = criteria.getTransactions();
        if (transactions == null || transactions.isEmpty()) {
            criteria.setTransactions(List.of("GI", "ADJ-OUT", "TRANSFER"));
        } else {
            List<String> normalized =
                    transactions.stream()
                            .filter(Objects::nonNull)
                            .map(value -> value.trim().toUpperCase(Locale.ROOT))
                            .filter(value -> !value.isEmpty())
                            .distinct()
                            .toList();
            if (normalized.isEmpty() || !ISSUE_TRANSACTIONS.containsAll(normalized)) {
                throw invalid();
            }
            criteria.setTransactions(normalized);
        }
        return criteria;
    }

    private void validatePeriod(GoodsIssueReportRequest request) {
        if (request.getFromDocumentDate() != null
                && request.getToDocumentDate() != null
                && request.getFromDocumentDate().isAfter(request.getToDocumentDate()))
            throw invalid();
    }

    private void validatePaging(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) throw invalid();
    }

    private Long companyId(RequestContext context) {
        Long companyId = context == null ? null : context.getCompanyId();
        if (companyId == null || companyId <= 0) throw invalid();
        return companyId;
    }

    private BusinessException invalid() {
        return new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
    }
}
