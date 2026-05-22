package com.xdp.inv.controller;

import com.xdp.inv.dto.request.WarehouseMonthlySummaryRequest;
import com.xdp.inv.service.summary.WarehouseMonthlySummaryService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/warehouse-monthly-summary")
@RequiredArgsConstructor
public class WarehouseMonthlySummaryController {

    private final WarehouseMonthlySummaryService service;

    @PostMapping
    @Operation(summary = "Warehouse Monthly Summary")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> summary(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Request") @Valid @RequestBody WarehouseMonthlySummaryRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.execute(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
