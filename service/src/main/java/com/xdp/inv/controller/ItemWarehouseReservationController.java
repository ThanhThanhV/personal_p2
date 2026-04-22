package com.xdp.inv.controller;

import com.xdp.inv.service.ReservationCommandService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("item-warehouse-reservation")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ItemWarehouseReservationController", description = "Item Warehouse Reservation Controller")
public class ItemWarehouseReservationController {

    final ReservationCommandService service;

    @PostMapping("/process/so/{policy}")
    @Operation(
            summary = "Process inventory by SO Transaction",
            description = "Process inventory reservation based on Sales Order transaction details"
    )
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processSO(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Policy") @PathVariable("policy") String policy,
            @Parameter(description = "Payload DTOs") @RequestBody List<BaseTransactionDTO> DTOs
    ) {
        try {
            service.processSO(RequestContext.of(cid, uid), policy, DTOs);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/process-cancel/so/{policy}")
    @Operation(
            summary = "Process cancel inventory by SO Transaction",
            description = "Process cancel inventory reservation based on Sales Order transaction details"
    )
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processCancelSO(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Policy") @PathVariable("policy") String policy,
            @Parameter(description = "Payload DTOs") @RequestBody List<BaseTransactionDTO> DTOs
    ) {
        try {
            service.processCancelSO(RequestContext.of(cid, uid), policy, DTOs);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/process/do")
    @Operation(
            summary = "Process inventory by DO Transaction",
            description = "Process inventory reservation based on Sales Order transaction details"
    )
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processDO(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTOs") @RequestBody List<BaseTransactionDTO> DTOs
    ) {
        try {
            service.processDO(RequestContext.of(cid, uid), DTOs);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/process-cancel/do")
    @Operation(
            summary = "Process cancel inventory by DO Transaction",
            description = "Process cancel inventory reservation based on Sales Order transaction details"
    )
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> processCancelDO(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTOs") @RequestBody List<BaseTransactionDTO> DTOs
    ) {
        try {
            service.processCancelDO(RequestContext.of(cid, uid), DTOs);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
