package com.xdp.inv.report.service;

import com.xdp.inv.report.dto.request.ItemHistoryReportRequest;
import com.xdp.inv.report.dto.response.ItemHistoryReportResponse;
import com.xdp.inv.report.repository.ItemHistoryReportCustomRepo;
import com.xdp.inv.report.repository.base.ReportQuery;
import com.xdp.inv.report.service.base.BaseReportService;
import com.xdp.lib.dto.RequestContext;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemHistoryReportService extends BaseReportService {

    final ItemHistoryReportCustomRepo repository;

    public Page<ItemHistoryReportResponse> report(
            RequestContext context,
            ItemHistoryReportRequest request,
            Pageable pageable
    ) {
        ItemHistoryReportRequest safeRequest = request != null ? request : new ItemHistoryReportRequest();
        ReportQuery query = resolveQuery(safeRequest).withHistoryFilters(
                normalizeCodes(safeRequest.getLotCodes()),
                normalizeCodes(safeRequest.getTransactionCodes()),
                safeRequest.getCanceled()
        );
        Pageable safePageable = normalizePageable(pageable);
        var result = repository.report(context, query, safePageable);
        return new PageImpl<>(result.records(), safePageable, result.totalRecords());
    }
}
