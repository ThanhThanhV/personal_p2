package com.xdp.inv.controller;

import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.service.report.AverageCostByFactoryService;
import com.xdp.inv.service.report.InventoryAgeReportService;
import com.xdp.inv.service.report.InventoryClosingStockService;
import com.xdp.inv.service.report.InventoryInboundOutboundService;
import com.xdp.inv.service.report.InventoryLedgerService;
import com.xdp.inv.service.report.InventoryReportDetailService;
import com.xdp.inv.service.report.InventoryReportService;
import com.xdp.inv.service.report.InventoryWarehouseTypeReportService;
import com.xdp.inv.service.report.ItemHistoryReportService;
import com.xdp.inv.service.report.ShiftHandoverReportService;
import com.xdp.inv.service.report.SlowMovingReportService;
import com.xdp.inv.service.report.WarehouseInventoryService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("report")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ReportController", description = "Report Controller")
public class ReportController {

    final WarehouseInventoryService warehouseInventoryService;
    final InventoryInboundOutboundService inventoryInboundOutboundService;
    final InventoryLedgerService inventoryLedgerService;
    final ItemHistoryReportService itemHistoryReportService;

    final InventoryReportService inventoryReportService;

    final InventoryAgeReportService inventoryAgeReportService;
    final InventoryWarehouseTypeReportService inventoryWarehouseTypeReportService;
    final AverageCostByFactoryService averageCostByFactoryService;

    final ShiftHandoverReportService shiftHandoverReportService;

    final SlowMovingReportService slowMovingReportService;
    final InventoryReportDetailService inventoryReportDetailService;
    final InventoryClosingStockService inventoryClosingStockService;

    // Báo cáo giá trị tồn kho theo kho chi tiết
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/inventory-closing-stock")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> inventoryClosingStock(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(inventoryClosingStockService.report(cid, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Báo cáo trạng thái tồn theo kho
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/inventory-status")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> InventoryStatus(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseInventoryService.reportV2(cid, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Báo cáo nhập xuất theo kho
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/inventory-movement")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> inventoryMovement(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(inventoryInboundOutboundService.getReport(cid, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Báo cáo tồn kho theo tài khoản
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/inventory-ledger")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> InventoryLedger(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(inventoryLedgerService.getReport(cid, uid));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Báo cáo lịch sử hàng hóa
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/item-history-report")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> ItemHistoryReport(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(itemHistoryReportService.getInventoryReport(cid));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * @deprecated Legacy report API scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/inventory-report")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> InventoryReport(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(inventoryReportService.report(cid, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Báo cáo tồn kho nhóm theo site (mỗi site chứa list kho con)
    /**
     * @deprecated Legacy report API retained temporarily and scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/inventory-report-by-site")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> InventoryReportBySite(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(inventoryReportService.reportBySite(cid, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Báo cáo tuổi hàng tôn kho
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/inventory-age-report")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> Inventory(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(inventoryAgeReportService.getInventoryAgeReport(cid));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Báo cáo tồn theo loại kho
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/inventory-warehouse-type-report")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> InventoryWarehouseTypeReport(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(inventoryWarehouseTypeReportService.generateReport(cid, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Giá trung bình của hàng hóa theo nhà máy
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/average-cost-by-factory-report")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> AverageCostByFactoryReport(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(averageCostByFactoryService.generateReport(cid));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * @deprecated Legacy report API scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/shift-handover-report")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> ShiftHandoverReport(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(shiftHandoverReportService.generateReport(cid, search, uid));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Báo cáo chậm luân chuyển
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/slow-moving-report")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> SlowMovingReport(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(slowMovingReportService.generateReport(cid, search, uid));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Báo cáo tồn kho chi tiết
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/inventory-report-detail")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> inventoryReportDetail(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(inventoryReportDetailService.reportDetail(cid, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    // Báo cáo trạng thái tồn theo kho
    @Deprecated(forRemoval = true)
    @Operation(deprecated = true)
    @PostMapping("/reports-exist-by-account")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> reportsExistByAccount(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryReportFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(warehouseInventoryService.reportByAccount(cid, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
