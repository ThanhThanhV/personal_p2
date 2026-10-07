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

@Service
@RequiredArgsConstructor
public class ItemHistoryReportServiceV2 {
    private final ItemHistoryReportCustomRepository repository;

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

    public List<ItemHistoryReportRow> export(
            RequestContext context,
            ItemHistoryReportRequest request,
            ItemHistoryReportSort sort,
            String direction) {
        return search(context, request, 0, Integer.MAX_VALUE, sort, direction).content();
    }
}
