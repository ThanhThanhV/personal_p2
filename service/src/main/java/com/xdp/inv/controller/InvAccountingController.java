package com.xdp.inv.controller;

import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/inv-accounting")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "InvAccountingController", description = "Inv Accounting Controller")
public class InvAccountingController {

    private final InvAccountingService invAccountingService;

    /**
     * Tạo mới InvAccounting
     */
    @PostMapping("/{invTransactionId}")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvTransactionId") @PathVariable("invTransactionId") Long invTransactionId,
            @Parameter(description = "Payload DTO") @RequestBody InvAccountingDTO dto
    ) {
        try {
            var response = invAccountingService.create(RequestContext.of(cid, uid), invTransactionId, dto);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Cập nhật InvAccounting
     */
    @PutMapping("/{id}")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id,
            @Parameter(description = "Payload DTO") @RequestBody InvAccountingDTO dto
    ) {
        try {
            var response = invAccountingService.update(RequestContext.of(cid, uid), id, dto);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tìm InvAccounting theo ID
     */
    @GetMapping("/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id
    ) {
        try {
            var response = invAccountingService.findById(RequestContext.of(cid, uid), id);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tìm tất cả InvAccounting theo ItemTransaction
     */
    @GetMapping("/transaction/{invTransactionId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByItemTransaction(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable InvTransactionId") @PathVariable("invTransactionId") Long invTransactionId
    ) {
        try {
            var response = invAccountingService.findByItemTransaction(RequestContext.of(cid, uid), invTransactionId);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Xóa InvAccounting theo ID
     */
    @DeleteMapping("/{id}")
    @ActionMapping(action = ApplicationPermission.DELETE)
    public ResponseEntity<?> deleteById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id
    ) {
        try {
            invAccountingService.deleteById(RequestContext.of(cid, uid), id);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/by-header/{headerId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByHeaderId(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable HeaderID") @PathVariable Long headerId
    ) {
        try {
            return ResponseUtils.handlerSuccess(invAccountingService.getInvAccountByHeader(RequestContext.of(cid, uid), headerId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/by-header/cogs/{headerId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByHeaderIdAndCogs(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable HeaderID") @PathVariable Long headerId
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    invAccountingService.getInvAccountBy(
                            RequestContext.of(cid, uid), headerId, ApplicationConstants.ItemAccountType.COGS.getValue()
                    )
            );
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
