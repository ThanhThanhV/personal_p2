package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.inv.dto.request.TransactionTypeRequest;
import com.xdp.inv.service.TransactionTypeService;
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
@RequestMapping("/transaction/type")
@RequiredArgsConstructor
public class TransactionTypeController {

    @Autowired
    private TransactionTypeService transactionTypeService;

    @PostMapping
    @Operation(summary = "Create new transaction type")
    @ActionMapping(action = TaskPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @Valid @RequestBody TransactionTypeRequest request) {
        try {
            return ResponseUtils.handlerSuccess(transactionTypeService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update existing transaction type")
    @ActionMapping(action = TaskPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @Valid @RequestBody TransactionTypeRequest request) {
        try {
            return ResponseUtils.handlerSuccess(transactionTypeService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PutMapping("/{id}/enable")
    @Operation(summary = "Enable transaction type")
    @ActionMapping(action = TaskPermission.UPDATE)
    public ResponseEntity<?> enable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(transactionTypeService.enable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Disable transaction type")
    @ActionMapping(action = TaskPermission.DELETE)
    public ResponseEntity<?> disable(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(transactionTypeService.disable(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get transaction type by ID")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(transactionTypeService.findById(RequestContext.of(companyId, requester), id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/module/{module}")
    @Operation(summary = "Get all transaction types by module")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> findByModule(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable String module) {
        try {
            return ResponseUtils.handlerSuccess(transactionTypeService.findByModule(RequestContext.of(companyId, requester), module));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/module/{module}/search")
    @Operation(summary = "Get all transaction types by module with paging and status filter")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getAllByModule(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable String module,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(transactionTypeService.getAllByModule(RequestContext.of(companyId, requester), module, keyword, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("/list/search")
    @Operation(summary = "Get all transaction types with paging and status filter")
    @ActionMapping(action = TaskPermission.VIEW)
    public ResponseEntity<?> getList(
            @RequestHeader("cid") Long companyId,
            @RequestHeader("uid") String requester,
            @Parameter(description = "Param Keyword") @RequestParam(value = "keyword", defaultValue = "#") String keyword,
            @Parameter(description = "Param Status") @RequestParam(name = "status", defaultValue = "-1") Integer status,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(transactionTypeService.getAll(RequestContext.of(companyId, requester), keyword, status, pageable));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}