package com.xdp.inv.report.item_history.service;

import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportResponse;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.repository.ItemHistoryReportCustomRepository;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.List;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRow;

// Lịch sử: gom GR/GI/TRANSFER/SPLIT/MERGE và ADJ; tăng dương, giảm âm, hủy đảo dấu.
// ADJ giữ tham chiếu từng dòng; tiền transaction phân bổ theo lượng lô, không cần join audit.
// Ví dụ ADJ-IN: transaction.total_amount=70, hai lô cùng giao dịch có quantity=2 và 3 (cùng đơn vị).
// Tổng lượng=5; tiền lô 1=70×2/5=28, lô 2=70×3/5=42; cộng lại đúng 70, không thành 140.
// ADJ-OUT tương ứng trả lượng -2/-3, tiền -28/-42; DOCUMENT-CANCEL đảo dấu lần nữa.
// SQL lấy scale công ty (tiền mặc định 0, lượng 3), lọc/sort rồi phân trang.
@Service
@RequiredArgsConstructor
public class ItemHistoryReportServiceV2 {
    private final ItemHistoryReportCustomRepository repository;

    // Kiểm tra company/kỳ, chuẩn hóa sort rồi gọi repository với paging yêu cầu. SQL lấy scale công ty và quy
    // đổi hiển thị, gom movement và tính total trước paging; Java dựng response.
    public ItemHistoryReportResponse search(
            RequestContext context,
            ItemHistoryReportRequest request,
            int page,
            int size,
            ItemHistoryReportSort sort,
            String direction) {
        Long cid = context == null ? null : context.getCompanyId();
        if (cid == null || cid <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_history_report_company_required);
        }
        if (request != null
                && request.getFromDate() != null
                && request.getToDate() != null
                && request.getFromDate().isAfter(request.getToDate())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_history_report_invalid_period);
        }
        String normalizedDirection =
                direction == null ? "DESC" : direction.trim().toUpperCase(Locale.ROOT);
        if (!normalizedDirection.equals("ASC") && !normalizedDirection.equals("DESC")) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_history_report_invalid_sort_direction);
        }
        ItemHistoryReportSort normalizedSort =
                sort == null ? ItemHistoryReportSort.TRANSACTION_DATE : sort;
        var dataset =
                repository.search(cid, request, page, size, normalizedSort, normalizedDirection);
        long totalPages =
                dataset.totalElements() == 0 ? 0 : (dataset.totalElements() + size - 1) / size;
        return new ItemHistoryReportResponse(
                dataset.rows(),
                page,
                size,
                dataset.totalElements(),
                totalPages
        );
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    public List<ItemHistoryReportRow> export(
            RequestContext context,
            ItemHistoryReportRequest request,
            ItemHistoryReportSort sort,
            String direction) {
        return search(context, request, 0, Integer.MAX_VALUE, sort, direction).content();
    }
}
