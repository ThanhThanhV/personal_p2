package com.xdp.inv.controller;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.inv.dto.request.LotTransactionRequest;
import com.xdp.inv.dto.request.LotTransactionTransferRequest;
import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.inv.service.LotTransactionService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("lot-transaction")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "LotTransactionController", description = "Lot Transaction Controller")
public class LotTransactionController {

    final LotTransactionService service;

    @PostMapping("/test-calculate/{invHeaderId}")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> testCalculate(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvHeaderID") @PathVariable(value = "invHeaderId") Long invHeaderId
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.testCalculate(RequestContext.of(cid, uid), invHeaderId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody LotTransactionSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/process-save-by-adjust/{invHeaderId}")
    @ActionMapping(action = {Permission.UPDATE, Permission.ADMIN})
    ResponseEntity<?> processSaveByAdjust(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvHeaderID") @PathVariable(value = "invHeaderId") Long invHeaderId,
            @Parameter(description = "Payload DTOs") @RequestBody List<LotTransactionDTO> DTOs
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.processSaveByAdjust(RequestContext.of(cid, uid), invHeaderId, DTOs));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @Deprecated
    @PutMapping("/process-save-by-transfer/{invHeaderId}")
    @ActionMapping(action = {Permission.UPDATE, Permission.ADMIN})
    ResponseEntity<?> processSaveByTransfer(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvHeaderID") @PathVariable(value = "invHeaderId") Long invHeaderId,
            @Parameter(description = "Payload Transfer Request") @RequestBody LotTransactionTransferRequest transferRequest
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.processSaveByTransfer(RequestContext.of(cid, uid), invHeaderId, transferRequest));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/process-save/{invHeaderId}")
    @ActionMapping(action = {Permission.UPDATE, Permission.ADMIN})
    ResponseEntity<?> processSave(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvHeaderID") @PathVariable(value = "invHeaderId") Long invHeaderId,
            @Parameter(description = "Payload Request") @RequestBody LotTransactionRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.processSave(RequestContext.of(cid, uid), invHeaderId, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/delete-by")
    @ActionMapping(action = {Permission.UPDATE, Permission.ADMIN})
    ResponseEntity<?> deleteBy(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Request") @RequestBody LotTransactionRequest request
    ) {
        try {
            service.deleteBy(RequestContext.of(cid, uid), request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/trace-lineage/{lotMasterId}")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> traceLineage(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable LotMasterID") @PathVariable(value = "lotMasterId") Long lotMasterId
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.getLotLineage(RequestContext.of(cid, uid), lotMasterId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
