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

@Service
@RequiredArgsConstructor
public class GoodsIssueReportService {
    private static final Set<String> ISSUE_TRANSACTIONS = Set.of("GI", "ADJ-OUT", "TRANSFER");
    private static final int MAX_PAGE_SIZE = 50;
    private final GoodsIssueReportRepository repository;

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
