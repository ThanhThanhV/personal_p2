package com.xdp.inv.mobile.controller;

import com.xdp.inv.mobile.service.InvHeaderMobileService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/mobile/inv-header")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "InvHeaderController", description = "Inv Header Controller")
public class InvHeaderMobileController {

    final InvHeaderMobileService invHeaderMobileService;

    @GetMapping("/count-task")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> countTask(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param Status") @RequestParam(value = "transaction") String transaction
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderMobileService.countTask(RequestContext.of(cid, uid), transaction));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get invoice header by ID")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderMobileService.getById(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping
    @Operation(summary = "Create new inv header")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload DTO") @Valid @RequestBody InvHeaderDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderMobileService.create(RequestContext.of(cid, uid), dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/update/{id}")
    @Operation(summary = "Update existing invoice header")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id,
            @Parameter(description = "Payload DTO") @Valid @RequestBody InvHeaderDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderMobileService.update(RequestContext.of(cid, uid), id, dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/start-request/{id}")
    @ActionMapping(action = Permission.UPDATE)
    public ResponseEntity<?> startRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Locate") @RequestHeader(value = "Accept-Language", defaultValue = "vi") String locale,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderMobileService.startRequest(RequestContext.of(cid, uid, locale), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/cancel-request")
    @ActionMapping(action = {Permission.CANCEL, Permission.ADMIN})
    ResponseEntity<?> cancelRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param Status") @RequestParam(value = "status", required = false) Integer status,
            @Parameter(description = "Payload Request") @RequestBody WorkflowRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(invHeaderMobileService.cancelRequest(RequestContext.of(cid, uid), status, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
