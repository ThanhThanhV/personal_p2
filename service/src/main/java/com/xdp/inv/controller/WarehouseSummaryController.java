/*
package com.xdp.inv.controller;

import com.xdp.inv.service.WarehouseSummaryService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import io.swagger.v3.oas.annotations.Parameter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("warehouse-summary")
@RequiredArgsConstructor
public class WarehouseSummaryController {

    private final WarehouseSummaryService service;

    @PostMapping("/info")
    @ActionMapping(action = Permission.VIEW)
    public ResponseEntity<?> getWarehouseSummary(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody BasicSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getWarehouseSummary(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/mirage-data")
    @ActionMapping(action = Permission.UPDATE)
    public ResponseEntity<?> mirageData(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "") String uid) {
        try {
            service.mirageDataByHistory(cid);
            return ResponseUtils.handlerSuccess();
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/test/{id}")
    @ActionMapping(action = Permission.UPDATE)
    public ResponseEntity<?> mirageData(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "") String uid,
            @PathVariable Long id
    ) {
        try {
            service.summaryWarehouse(cid, List.of(id));
            return ResponseUtils.handlerSuccess();
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}
*/
