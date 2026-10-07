package com.xdp.inv.report.stock_card.controller;

import com.xdp.inv.report.stock_card.dto.StockCardRequest;
import com.xdp.inv.report.stock_card.service.StockCardService;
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
@Tag(name = "Thẻ kho / Sổ chi tiết vật tư")
public class StockCardController {

    private final StockCardService service;

    @PostMapping("/stock-card")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary =
                    "Thẻ kho: tồn đầu từ closingAmount tháng liền trước + chi tiết từng giao dịch")
    public ResponseEntity<?> stockCard(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody(required = false) StockCardRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
