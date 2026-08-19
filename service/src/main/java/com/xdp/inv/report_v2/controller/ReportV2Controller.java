package com.xdp.inv.report_v2.controller;

import com.xdp.inv.report_v2.dto.InventoryMovementV2Filter;
import com.xdp.inv.report_v2.service.ReportV2Service;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("report/v2")
@RequiredArgsConstructor
@Tag(name = "ReportV2Controller", description = "Report V2 Controller")
public class ReportV2Controller {

    private final ReportV2Service reportV2Service;

    //Tổng hợp nhập xuất tồn theo kho
    @PostMapping("/inventory-movement")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> inventoryMovementByWarehouse(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody InventoryMovementV2Filter filter
    ) {
        try {
            return ResponseUtils.handlerSuccess(reportV2Service.getReportMovementByWarehouse(RequestContext.of(cid, uid), filter));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
