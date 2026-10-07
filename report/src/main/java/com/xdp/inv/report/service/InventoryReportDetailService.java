package com.xdp.inv.report.service;

import com.xdp.inv.report.dto.request.InventoryReportRequest;
import com.xdp.inv.report.dto.response.InventoryReportResponse;
import com.xdp.inv.report.repository.InventoryReportCustomRepo;
import com.xdp.inv.report.service.base.BaseInventoryReportService;
import com.xdp.inv.report.service.base.ReportMetadataService;
import com.xdp.lib.dto.RequestContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
public class InventoryReportDetailService extends BaseInventoryReportService {

    public InventoryReportDetailService(
            InventoryReportCustomRepo repository,
            ReportMetadataService metadataService
    ) {
        super(repository, metadataService);
    }

    public Page<InventoryReportResponse> report(
            RequestContext context,
            InventoryReportRequest request,
            Pageable pageable
    ) {
        return execute(context, request, pageable, true);
    }
}
