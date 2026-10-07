package com.xdp.inv.report.closing_stock.controller;

import com.xdp.inv.report.closing_stock.dto.ClosingStockV2Request;
import com.xdp.inv.report.closing_stock.service.ClosingStockV2Service;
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
@Tag(name = "Tồn cuối kỳ V2")
public class ClosingStockV2Controller {

    private final ClosingStockV2Service service;

    @PostMapping("/closing-stock")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Tồn cuối kỳ: SL từ inv_transaction, giá trung bình từ PricingPeriodBalance")
    public ResponseEntity<?> closingStock(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody(required = false) ClosingStockV2Request request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.searchByInvTx(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/closing-stock-test")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Tồn cuối kỳ (test): SL+GT từ item_warehouse_history")
    public ResponseEntity<?> closingStockTest(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody(required = false) ClosingStockV2Request request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
