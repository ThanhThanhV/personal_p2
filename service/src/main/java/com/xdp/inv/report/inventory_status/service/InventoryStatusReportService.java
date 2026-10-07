package com.xdp.inv.report.inventory_status.service;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportResponse;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import com.xdp.inv.report.inventory.dto.InventoryBalanceScope;
import com.xdp.inv.report.inventory.service.InventoryBalanceReportService;
import com.xdp.inv.report.inventory_status.dto.InventoryStatusReportResponse;
import com.xdp.inv.report.inventory_status.dto.InventoryStatusReportRow;
import com.xdp.inv.report.inventory_status.dto.InventoryStatusReportTotal;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

// Tình trạng tồn: gọi nhập-xuất-tồn scope WAREHOUSE rồi ánh xạ cột lượng, giữ total/paging.
// Ví dụ inventory trả đầu=10, nhập=3, xuất=2, cuối=10+3-2=11 cái cho một hàng/kho/unit.
// Inventory-status ánh xạ nguyên bốn cột lượng này; không lấy on_hand hiện tại để thay số cuối kỳ.
@Service
@RequiredArgsConstructor
public class InventoryStatusReportService {

    private final InventoryBalanceReportService inventoryReportService;

    // Ép scope WAREHOUSE, gọi báo cáo nhập-xuất-tồn rồi ánh xạ cột lượng. Giữ số liệu tổng và thông tin trang
    // của nguồn để không tạo pipeline tính tồn thứ hai.
    public InventoryStatusReportResponse search(
            RequestContext context,
            InventoryBalanceReportRequest request,
            Integer page,
            Integer size) {
        InventoryBalanceReportRequest criteria =
                request == null ? new InventoryBalanceReportRequest() : request;
        criteria.setScope(InventoryBalanceScope.WAREHOUSE);
        InventoryBalanceReportResponse source =
                inventoryReportService.search(context, criteria, page, size);
        return new InventoryStatusReportResponse(
                source.fromMonth(),
                source.toMonth(),
                source.dataAsOf(),
                new InventoryStatusReportTotal(
                    source.total().openingQty(),
                    source.total().importQty(),
                    source.total().exportQty(),
                    source.total().closingQty(),
                    source.total().mixedUnits()),
                source.content().stream().map(this::toRow).toList(),
                source.page(),
                source.size(),
                source.totalElements(),
                source.totalPages()
        );
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    public List<InventoryStatusReportRow> export(
            RequestContext context, InventoryBalanceReportRequest request) {
        InventoryBalanceReportRequest criteria =
                request == null ? new InventoryBalanceReportRequest() : request;
        criteria.setScope(InventoryBalanceScope.WAREHOUSE);
        return inventoryReportService.export(context, criteria).stream().map(this::toRow).toList();
    }

    private InventoryStatusReportRow toRow(InventoryBalanceReportRow row) {
        return new InventoryStatusReportRow(
                row.siteId(),
                row.siteCode(),
                row.siteName(),
                row.warehouseId(),
                row.warehouseCode(),
                row.warehouseName(),
                row.warehouseType(),
                row.itemId(),
                row.itemCode(),
                row.itemName(),
                row.goodsTypeId(),
                row.goodsTypeCode(),
                row.goodsTypeName(),
                row.goodsGroupId(),
                row.goodsGroupCode(),
                row.goodsGroupName(),
                row.unit(),
                row.unitName(),
                row.openingQty(),
                row.importQty(),
                row.exportQty(),
                row.closingQty()
        );
    }
}
