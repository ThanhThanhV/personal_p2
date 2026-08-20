package com.xdp.inv.report.slow_moving.controller;

import com.xdp.inv.report.slow_moving.dto.SlowMovingItemsRequest;
import com.xdp.inv.report.slow_moving.service.SlowMovingItemsService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/report-v2")
public class SlowMovingItemsController {

    private final SlowMovingItemsService service;

    @PostMapping({"/slow-moving-items"})
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Báo cáo hàng hóa, vật tư chậm luân chuyển")
    public ResponseEntity<?> search(@RequestHeader("cid") Long companyId,
                                    @RequestHeader(value = "uid", defaultValue = "system") String requester,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "50") int size,
                                    @RequestBody(required = false) SlowMovingItemsRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(companyId, requester), request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/slow-moving-items/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Export báo cáo hàng hóa, vật tư chậm luân chuyển")
    public ResponseEntity<?> export(@RequestHeader("cid") Long companyId,
                                    @RequestHeader(value = "uid", defaultValue = "system") String requester,
                                    @RequestBody(required = false) SlowMovingItemsRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.export(RequestContext.of(companyId, requester), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

}

