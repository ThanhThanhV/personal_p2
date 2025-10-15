package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvHeaderBatch;
import com.xdp.inv.dto.request.InvHeaderRequest;
import com.xdp.inv.dto.request.WorkflowRequest;
import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/inv-header")
@RequiredArgsConstructor
public class InvHeaderController {

    @Autowired
    private InvHeaderService invHeaderService;

    @PostMapping
    @Operation(summary = "Create new invoice header")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @Valid @RequestBody InvHeaderRequest request) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update existing invoice header")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @Valid @RequestBody InvHeaderRequest request) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable invoice header")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> enable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.enable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable invoice header")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> disable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.disable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get invoice header by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.findById(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }


    @PostMapping("/list/search")
    @Operation(summary = "Get all invoice headers with paging and status filter")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getList(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody InvHeaderSearch searchRequest,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.search(RequestContext.of(companyId, requester), searchRequest, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/on-start/{id}")
    @ActionMapping(action = Permission.UPDATE)
    public ResponseEntity<?> onStart(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "") String uid,
            @RequestHeader(value = "Accept-Language", defaultValue = "vi") String locale,
            @PathVariable("id") Long id,
            @Valid @RequestBody InvHeaderRequest request) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.onStart(RequestContext.of(cid, uid, locale), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/cancel-request")
    @ActionMapping(action = {Permission.CANCEL, Permission.ADMIN})
    ResponseEntity<?> cancelRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Request") @RequestBody WorkflowRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.cancelRequest(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/on-finish")
    @ActionMapping(action = Permission.UPDATE)
    public ResponseEntity<?> finishRequest(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "") String uid,
            @RequestParam(name = "status", required = true) Integer status,
            @Valid @RequestBody Map<String, Object> request) {
        try {
            invHeaderService.finishRequest(RequestContext.of(cid, uid), request, status);
            return ResponseUtils.handlerSuccess();
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }


    @PostMapping("/import")
    @Operation(summary = "Import data from list", description = "Import data from list of DTOs using optimized code generation")
    public ResponseEntity<?> importFromList(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestParam(value = "update", defaultValue = "0") boolean update,
            @RequestBody List<InvHeaderBatch> raws) {
        try {
            Map<String, Object> result = invHeaderService.importHeaders(RequestContext.of(companyId, requester), update, raws);
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/export")
    @Operation(summary = "Import data from list", description = "Import data from list of DTOs using optimized code generation")
    public ResponseEntity<?> importFromList(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody InvHeaderSearch payload) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.export(RequestContext.of(companyId, requester), payload));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
