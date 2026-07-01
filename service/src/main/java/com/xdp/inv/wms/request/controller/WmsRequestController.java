package com.xdp.inv.wms.request.controller;

import com.xdp.inv.wms.request.dto.WmsRequestDetailDTO;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderRefDTO;
import com.xdp.inv.wms.request.dto.WmsRequestSearchDTO;
import com.xdp.inv.wms.request.service.WmsRequestService;
import com.xdp.inv.wms.request.service.WmsRequestTransitionService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/wms/request")
@RequiredArgsConstructor
@Tag(name = "WmsRequestController", description = "WMS Planning Request Controller")
public class WmsRequestController {

    private final WmsRequestService wmsRequestService;
    private final WmsRequestTransitionService wmsRequestTransitionService;

    @PostMapping
    @Operation(summary = "Create WMS planning request manually")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody WmsRequestDetailDTO requestDetail
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.createRequest(
                    RequestContext.of(cid, uid), requestDetail.getHeader(), requestDetail.getLines()
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update manual WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id,
            @RequestBody WmsRequestDetailDTO requestDetail
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.updateRequest(
                    RequestContext.of(cid, uid), id, requestDetail.getHeader(), requestDetail.getLines()
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete manual WMS planning request")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> delete(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            wmsRequestService.deleteRequest(RequestContext.of(cid, uid), id);
            return ResponseUtils.handlerSuccess("Deleted successfully");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get planning request details")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getDetail(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id,
            @RequestParam(name = "pendingOnly", required = false, defaultValue = "false") Boolean pendingOnly
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.getRequestDetail(RequestContext.of(cid, uid), id, pendingOnly));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/code/{code}")
    @Operation(summary = "Get planning request details by code")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getDetailByCode(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("code") String code,
            @RequestParam(name = "pendingOnly", required = false, defaultValue = "false") Boolean pendingOnly
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.getRequestDetailByCode(RequestContext.of(cid, uid), code, pendingOnly));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/reference-lines")
    @Operation(summary = "Get request lines for reference lookup (combines TRN pairs)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getReferenceLines(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(name = "requestCode") String requestCode,
            @RequestParam(name = "pendingOnly", required = false, defaultValue = "false") Boolean pendingOnly
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.getReferenceLines(RequestContext.of(cid, uid), requestCode, pendingOnly));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/reference-headers")
    @Operation(summary = "Search reference headers for lookup (includes both standard requests and active audits)")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getReferenceHeaders(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(name = "type") String type,
            @RequestParam(name = "keyword", defaultValue = "#") String keyword,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.getReferenceHeaders(RequestContext.of(cid, uid), type, keyword, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(summary = "Search planning requests")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody WmsRequestSearchDTO payload,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.searchRequests(
                    RequestContext.of(cid, uid),
                    payload.getKeyword() != null ? payload.getKeyword() : "#",
                    payload.getType(),
                    payload.getStatus(),
                    pageable
            ));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Approve WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> approve(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestTransitionService.approve(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Reject WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> reject(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestTransitionService.reject(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{id}/close")
    @Operation(summary = "Close WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> close(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestTransitionService.close(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/start-request/{id}")
    @Operation(summary = "Start workflow request for WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> startRequest(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.startRequest(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/cancel-request")
    @Operation(summary = "Cancel workflow request for WMS planning request")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> cancelRequest(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "status", required = false) Integer status,
            @RequestBody WorkflowRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(wmsRequestService.cancelRequest(RequestContext.of(cid, uid), status, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/finish-request")
    @Operation(summary = "Finish workflow request for WMS planning request (Approve/Reject)")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> finishRequest(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(value = "status") Integer status,
            @RequestBody WorkflowRequest request
    ) {
        try {
            wmsRequestService.finishRequest(RequestContext.of(cid, uid), status, request);
            return ResponseUtils.handlerSuccess("Workflow finished successfully");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
