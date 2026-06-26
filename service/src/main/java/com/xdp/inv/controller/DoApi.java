package com.xdp.inv.controller;

import com.xdp.inv.dto.pos.DoHeaderDTO;
import com.xdp.inv.model.pos.DoHeaderLog;
import com.xdp.inv.service.pos.PosService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.inv.utils.ApplicationPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("do-api")
@RequiredArgsConstructor
@Tag(name = "Delivery Order Integration API", description = "APIs for POS Delivery Order integration, logs and retry mechanism")
@Slf4j
public class DoApi {

    private final PosService posService;

    @GetMapping("search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(summary = "Search Delivery Orders including details and payments")
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<DoHeaderDTO> result = posService.searchDo(cid, search, pageable);
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("logs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(summary = "Get Delivery Order integration logs")
    public ResponseEntity<?> getLogs(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @RequestParam(required = false) String processingStatus,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<DoHeaderLog> result = posService.filterLogs(cid, processingStatus, state, search, pageable);
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("retry")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @Operation(summary = "Reprocess / Retry POS Delivery Order integration flows (warehouse, bom, payment, invoice) if there are errors")
    public ResponseEntity<?> retry(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @Parameter(description = "Id of User") @RequestHeader String uid,
            @RequestParam Long doId,
            @RequestParam(defaultValue = "false") boolean warehouse,
            @RequestParam(defaultValue = "false") boolean invoice,
            @RequestParam(defaultValue = "false") boolean payment,
            @RequestParam(defaultValue = "false") boolean bom
    ) {
        try {
            posService.retryIntegration(cid, uid, doId, warehouse, invoice, payment, bom);
            return ResponseUtils.handlerSuccess("Success");
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}
