package com.xdp.inv.report.service.base;

import com.xdp.inv.report.dto.request.InventoryReportRequest;
import com.xdp.inv.report.dto.response.InventoryReportResponse;
import com.xdp.inv.report.repository.InventoryReportCustomRepo;
import com.xdp.inv.report.repository.base.ReportPage;
import com.xdp.inv.report.repository.base.ReportQuery;
import com.xdp.lib.dto.RequestContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;

public abstract class BaseInventoryReportService extends BaseReportService {

    private final InventoryReportCustomRepo repository;

    private final ReportMetadataService metadataService;

    protected BaseInventoryReportService(
            InventoryReportCustomRepo repository,
            ReportMetadataService metadataService
    ) {
        this.repository = repository;
        this.metadataService = metadataService;
    }

    protected Page<InventoryReportResponse> execute(
            RequestContext context,
            InventoryReportRequest request,
            Pageable pageable,
            boolean detail
    ) {
        InventoryReportRequest safeRequest = request != null ? request : new InventoryReportRequest();
        ReportQuery query = resolveQuery(safeRequest);
        Pageable safePageable = normalizePageable(pageable);
        boolean useMonthlySummary = Boolean.TRUE.equals(safeRequest.getUseMonthlySummary());
        ReportPage<InventoryReportResponse> result = detail
                ? repository.reportDetail(context, query, safePageable, useMonthlySummary)
                : repository.report(context, query, safePageable, useMonthlySummary);

        enrichUnitNames(context.getCompanyId(), result.records());
        return new PageImpl<>(result.records(), safePageable, result.totalRecords());
    }

    private void enrichUnitNames(Long companyId, List<InventoryReportResponse> records) {
        if (records.isEmpty()) {
            return;
        }

        Map<String, String> unitNames = metadataService.getUnitNames(companyId);
        for (InventoryReportResponse record : records) {
            record.setUnitName(unitNames.getOrDefault(record.getUnitCode(), record.getUnitCode()));
        }
    }
}
