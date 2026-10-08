package com.xdp.inv.controller;

import com.xdp.inv.dto.request.GrPoReferenceRequest;
import com.xdp.inv.service.GrPoReferenceQueryService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/gr-po")
@RequiredArgsConstructor
@Tag(name = "GR-PO", description = "Chon GR nguon theo scope phieu kho va so luong kha dung")
public class GrPoController {
    private final GrPoReferenceQueryService service;

    @PostMapping("/refs")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "GR con kha dung; receiptCode null/rong/# la tao moi, phieu PO day chi thay GR goc")
    public ResponseEntity<?> refs(@RequestHeader(name = "cid", defaultValue = "0") Long cid,
                                  @RequestHeader(name = "uid", defaultValue = "system") String uid,
                                  @Valid @RequestBody GrPoReferenceRequest request, Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(service.refs(RequestContext.of(cid, uid), request, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/lines")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Dong GR va so luong con duoc keo, kiem tra lai scope tren server")
    public ResponseEntity<?> lines(@RequestHeader(name = "cid", defaultValue = "0") Long cid,
                                   @RequestHeader(name = "uid", defaultValue = "system") String uid,
                                   @Valid @RequestBody GrPoReferenceRequest request, Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(service.lines(RequestContext.of(cid, uid), request, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
