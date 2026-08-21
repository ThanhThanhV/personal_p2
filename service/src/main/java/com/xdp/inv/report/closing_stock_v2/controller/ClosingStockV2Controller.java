package com.xdp.inv.report.closing_stock_v2.controller;

import com.xdp.inv.report.closing_stock_v2.dto.ClosingStockV2Request;
import com.xdp.inv.report.closing_stock_v2.service.ClosingStockV2Service;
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
@Tag(name = "Tồn cuối kỳ V2 (WarehouseMonthlySummary + history)")
public class ClosingStockV2Controller {

    private final ClosingStockV2Service service;

    @PostMapping("/closing-stock")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Tồn cuối kỳ: kết hợp WarehouseMonthlySummary (tháng chốt) + history (gap + period)")
    public ResponseEntity<?> search(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody(required = false) ClosingStockV2Request request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
