package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvAccountingRequest;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/accounting")
@RequiredArgsConstructor
@Slf4j
public class InvAccountingController {

    private final InvAccountingService invAccountingService;

    /**
     * Tạo mới InvAccounting
     */
    @PostMapping("/{invTranId}")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable("invTranId") Long invTranId,
            @RequestBody InvAccountingRequest request) {
        log.info("Nhận yêu cầu tạo InvAccounting");
        try {
            var response = invAccountingService.create(RequestContext.of(companyId, requester), invTranId, request);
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
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @RequestBody InvAccountingRequest request) {
        log.info("Nhận yêu cầu cập nhật InvAccounting: {}", id);
        try {
            var response = invAccountingService.update(RequestContext.of(companyId, requester), id, request);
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
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        log.info("Nhận yêu cầu tìm InvAccounting: {}", id);
        try {
            var response = invAccountingService.findById(RequestContext.of(companyId, requester), id);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tìm tất cả InvAccounting theo ItemTransaction
     */
    @GetMapping("/transaction/{itemTransactionId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findByItemTransaction(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long itemTransactionId) {
        log.info("Nhận yêu cầu tìm InvAccounting theo ItemTransaction: {}", itemTransactionId);
        try {
            var response = invAccountingService.findByItemTransaction(RequestContext.of(companyId, requester), itemTransactionId);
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
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        log.info("Nhận yêu cầu xóa InvAccounting: {}", id);
        try {
            invAccountingService.deleteById(RequestContext.of(companyId, requester), id);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
