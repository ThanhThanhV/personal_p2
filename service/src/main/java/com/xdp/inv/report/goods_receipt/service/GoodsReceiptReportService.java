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

// Bảng kê nhập: GR/ADJ-IN từ transaction; TRANSFER lấy TARGET và tra SOURCE cùng tenant/ref.
// Chọn phiếu có dòng khớp → phân trang phiếu → trả đủ detail và gom hạch toán riêng.
// Ví dụ phiếu nhập P có A: 2 cái/20 tiền và B: 3 cái/45 tiền; lọc hàng A vẫn lấy cả hai dòng P.
// P có tổng lượng=2+3=5 cái, tổng tiền=20+45=65; size=1 nghĩa một phiếu, không phải một detail.
// Nếu B là 3 kg: tổng lượng=null, mixedUnits=true; tổng tiền vẫn 65 (cùng đơn vị tiền).
// LSX/ref lấy transaction nguồn; adjustmentType nhận diện điều chỉnh tăng kiểm kê.
@Service
@RequiredArgsConstructor
public class GoodsReceiptReportService {

    private static final Set<String> RECEIPT_TRANSACTIONS = Set.of("GR", "ADJ-IN", "TRANSFER");
    private static final int MAX_PAGE_SIZE = 50;
    private final GoodsReceiptReportRepository repository;

    // Kiểm tra company, kỳ và paging; chuẩn hóa loại nhập GR/ADJ-IN/TRANSFER. Repository phân trang phiếu rồi
    // trả đủ detail và đối soát; totalPages dựa số phiếu, không số dòng.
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

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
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
