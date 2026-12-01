package com.xdp.inv.mcp.service;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.dto.InvChatReports.Alert;
import com.xdp.inv.mcp.dto.InvChatReports.Alerts;
import com.xdp.inv.mcp.dto.InvChatReports.Movement;
import com.xdp.inv.mcp.dto.InvChatReports.Movements;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvQueryScope.Scope;
import com.xdp.inv.mcp.utils.InvToolInputUtils;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportResponse;
import com.xdp.inv.report.inventory_alert.service.InventoryAlertReportService;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportResponse;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.service.ItemHistoryReportServiceV2;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Adapter báo cáo chat: kiểm kỳ/scope trước khi gọi báo cáo và chỉ map thông tin lượng.
 * Không công bố giá trị tiền hoặc suy tổng toàn bộ từ một trang.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvReportQueryService {
    private final InvQueryScope scopes;
    private final ItemHistoryReportServiceV2 movements;
    private final InventoryAlertReportService alerts;

    /**
     * Tra lịch sử theo from/to inclusive của báo cáo gốc, không dùng quy tắc stockBefore exclusive.
     */
    public Movements movements(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            Set<String> itemCodes,
            String from,
            String to,
            Integer page,
            Integer size
    ) {
        PageRequest paging = InvToolInputUtils.page(page, size);
        Instant fromDate = InvToolInputUtils.instant(from);
        Instant toDate = InvToolInputUtils.instant(to);
        InvToolInputUtils.historyRange(fromDate, toDate);
        Scope scope = scopes.resolve(context, siteCodes, warehouseCodes);
        ItemHistoryReportRequest filter = new ItemHistoryReportRequest();
        filter.setSiteIds(List.copyOf(scope.siteIds()));
        filter.setWarehouseIds(List.copyOf(scope.warehouseIds()));
        filter.setItemIds(scopes.items(context, itemCodes).values().stream().map(ItemDTO::getId).toList());
        filter.setFromDate(fromDate);
        filter.setToDate(toDate);
        ItemHistoryReportResponse result = movements.search(context, filter, paging.getPageNumber(),
                paging.getPageSize(), ItemHistoryReportSort.TRANSACTION_DATE, Sort.Direction.DESC.name());
        List<Movement> rows = result.content().stream().map(row -> new Movement(row.itemCode(), row.itemName(),
                row.siteCode(), row.warehouseCode(), row.transactionCode(), row.transactionType(), row.documentNumber(),
                row.batchNumber(), row.transactionDate(), row.quantity(), row.baseUnit(), row.exchangeUnit(),
                row.canceled())).toList();
        return new Movements(context.getRequestTime(), fromDate, toDate, scope.siteCodes(), scope.warehouseCodes(),
                InvChatPage.of(rows, result.page(), result.size(), result.totalElements()));
    }

    /**
     * Tra cảnh báo tại cuối ngày đã xác định; thiếu checkpoint là lỗi nghiệp vụ, không phải danh sách cảnh báo rỗng.
     */
    public Alerts alerts(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            String endOfDay,
            Integer page,
            Integer size
    ) {
        PageRequest paging = InvToolInputUtils.page(page, size);
        LocalDate date = InvToolInputUtils.date(endOfDay);
        Scope scope = scopes.resolve(context, siteCodes, warehouseCodes);
        InventoryAlertReportRequest filter = new InventoryAlertReportRequest();
        filter.setToDate(date);
        filter.setSiteIds(List.copyOf(scope.siteIds()));
        filter.setWarehouseIds(List.copyOf(scope.warehouseIds()));
        InventoryAlertReportResponse result =
                alerts.search(context, filter, paging.getPageNumber(), paging.getPageSize());
        List<Alert> rows = result.content().stream().map(row -> new Alert(row.itemCode(), row.itemName(), row.unit(),
                row.quantity(), row.minimumQuantity(), row.maximumQuantity())).toList();
        // Không công bố totalAmount/totalQuantity của báo cáo khi chưa có quyền giá và chưa đồng nhất đơn vị.
        return new Alerts(context.getRequestTime(), result.toDate(), result.dataAsOf(), scope.siteCodes(),
                scope.warehouseCodes(),
                InvChatPage.of(rows, result.page(), result.size(), result.totalElements()));
    }
}
