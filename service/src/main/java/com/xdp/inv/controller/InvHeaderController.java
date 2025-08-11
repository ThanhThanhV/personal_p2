package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.inv.dto.InvHeaderRequest;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.utils.TaskPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/inv-header")
@RequiredArgsConstructor
public class InvHeaderController {

    @Autowired
    private InvHeaderService invHeaderService;

    @PostMapping
    @Operation(summary = "Create new invoice header")
    @ActionMapping(action = TaskPermission.CREATE)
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
    @ActionMapping(action = TaskPermission.UPDATE)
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
    @ActionMapping(action = TaskPermission.UPDATE)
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
    @ActionMapping(action = TaskPermission.DELETE)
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
    @ActionMapping(action = TaskPermission.VIEW)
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

    @GetMapping("/ref-type/{refType}")
    @Operation(summary = "Get all invoice headers by reference type")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> findByRefType(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable String refType) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.findByRefType(RequestContext.of(companyId, requester), refType));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/application/{application}")
    @Operation(summary = "Get all invoice headers by application")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> findByApplication(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable String application) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.findByApplication(RequestContext.of(companyId, requester), application));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/ref-type/{refType}/search")
    @Operation(summary = "Get all invoice headers by reference type with paging and status filter")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getAllByRefType(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable String refType,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.getAllByRefType(RequestContext.of(companyId, requester), refType, keyword, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/application/{application}/search")
    @Operation(summary = "Get all invoice headers by application with paging and status filter")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getAllByApplication(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable String application,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.getAllByApplication(RequestContext.of(companyId, requester), application, keyword, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/list/search")
    @Operation(summary = "Get all invoice headers with paging and status filter")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getList(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderService.getAll(RequestContext.of(companyId, requester), keyword, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}
