package com.xdp.inv.report.goods_receipt.service;

import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportRequest;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportResponse;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportHeader;
import com.xdp.inv.report.goods_receipt.repository.GoodsReceiptReportRepository;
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
public class GoodsReceiptReportService {

    private static final Set<String> RECEIPT_TRANSACTIONS = Set.of("GR", "ADJ-IN", "TRANSFER");
    private static final int MAX_PAGE_SIZE = 50;
    private final GoodsReceiptReportRepository repository;

    @Transactional(readOnly = true)
    public GoodsReceiptReportResponse search(
            RequestContext context, GoodsReceiptReportRequest request, int page, int size) {
        Long cid = companyId(context);
        validatePaging(page, size);
        GoodsReceiptReportRequest criteria = normalize(request);
        validatePeriod(criteria);
        var dataset = repository.searchHeaders(cid, criteria, page, size);
        long totalPages =
                dataset.totalElements() == 0 ? 0 : (dataset.totalElements() + size - 1) / size;
        return new GoodsReceiptReportResponse(
                dataset.rows(),
                page,
                size,
                dataset.totalElements(),
                totalPages
        );
    }

    @Transactional(readOnly = true)
    public List<GoodsReceiptReportHeader> export(
            RequestContext context, GoodsReceiptReportRequest request) {
        Long cid = companyId(context);
        GoodsReceiptReportRequest criteria = normalize(request);
        validatePeriod(criteria);
        return repository.searchHeaders(cid, criteria, 0, Integer.MAX_VALUE).rows();
    }

    private GoodsReceiptReportRequest normalize(GoodsReceiptReportRequest request) {
        GoodsReceiptReportRequest criteria =
                request == null ? new GoodsReceiptReportRequest() : request;
        List<String> transactions = criteria.getTransactions();
        if (transactions == null || transactions.isEmpty()) {
            criteria.setTransactions(List.of("GR", "ADJ-IN", "TRANSFER"));
        } else {
            List<String> normalized =
                    transactions.stream()
                            .filter(Objects::nonNull)
                            .map(value -> value.trim().toUpperCase(Locale.ROOT))
                            .filter(value -> !value.isEmpty())
                            .distinct()
                            .toList();
            if (normalized.isEmpty() || !RECEIPT_TRANSACTIONS.containsAll(normalized)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
            }
            criteria.setTransactions(normalized);
        }
        return criteria;
    }

    private void validatePeriod(GoodsReceiptReportRequest request) {
        if (request.getFromDocumentDate() != null
                && request.getToDocumentDate() != null
                && request.getFromDocumentDate().isAfter(request.getToDocumentDate())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
    }

    private void validatePaging(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
    }

    private Long companyId(RequestContext context) {
        Long cid = context == null ? null : context.getCompanyId();
        if (cid == null || cid <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        return cid;
    }
}
