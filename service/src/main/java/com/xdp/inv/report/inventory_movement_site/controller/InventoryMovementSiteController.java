package com.xdp.inv.report.inventory_movement_site.controller;

import com.xdp.inv.report.inventory_movement_site.dto.InventoryMovementSiteRequest;
import com.xdp.inv.report.inventory_movement_site.dto.InventoryMovementSummaryRequest;
import com.xdp.inv.report.inventory_movement_site.service.InventoryMovementSiteService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/report-v2")
@Tag(name = "Xuất nhập tồn theo site")
public class InventoryMovementSiteController {

    private final InventoryMovementSiteService service;

    @PostMapping("/inventory-movement-site")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Báo cáo xuất nhập tồn theo site: kết hợp WarehouseMonthlySummary (tháng chốt) + history (gap + period)")
    public ResponseEntity<?> search(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody(required = false) InventoryMovementSiteRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/inventory-movement-summary")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Báo cáo tổng hợp xuất nhập tồn: gộp tất cả site, group theo item")
    public ResponseEntity<?> summarize(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody(required = false) InventoryMovementSummaryRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.summarize(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
