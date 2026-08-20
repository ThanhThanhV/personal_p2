package com.xdp.inv.report.inventory_alert.controller;

import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.service.InventoryAlertReportService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/report-v2")
@Tag(name = "Báo động tồn kho vật tư V2")
public class InventoryAlertReportController {

    private final InventoryAlertReportService service;

    @PostMapping("/inventory-alert")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Báo cáo báo động tồn kho vật tư",
            description = "Chỉ trả vật tư có tồn cuối ngày thấp hơn mức tối thiểu hoặc cao hơn mức tối đa.")
    public ResponseEntity<?> search(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) Integer page,
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(500) Integer size,
            @Valid @RequestBody InventoryAlertReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(RequestContext.of(cid, uid), request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/inventory-alert/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Xuất toàn bộ báo động tồn kho vật tư theo bộ lọc")
    public ResponseEntity<?> export(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody InventoryAlertReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.export(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
