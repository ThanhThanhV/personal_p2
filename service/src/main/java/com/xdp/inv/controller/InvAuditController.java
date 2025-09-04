package com.xdp.inv.controller;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.AuditDetailRequest;
import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.inv.dto.request.InvAuditRequest;
import com.xdp.inv.dto.response.InvAuditResponse;
import com.xdp.inv.dto.search.InvAuditDetailSearch;
import com.xdp.inv.dto.search.InvAuditSearch;
import com.xdp.inv.service.InvAuditService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/audit")
@RequiredArgsConstructor
@Slf4j
public class InvAuditController {

    private final InvAuditService invAuditService;

    /**
     * Tạo mới InvStatistic
     */
    @PostMapping
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody InvAuditRequest request) {
        log.info("Nhận yêu cầu tạo InvStatistic: {}", request.getCode());
        try {
            return ResponseUtils.handlerSuccess(invAuditService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tạo mới InvStatistic
     */
    @PostMapping("/detail")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> createDetail(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody AuditDetailRequest request) {
        try {
            invAuditService.createAuditDetail(RequestContext.of(companyId, requester), request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Cập nhật InvStatistic
     */
    @PutMapping("/{id}")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @RequestBody InvAuditRequest request) {
        log.info("Nhận yêu cầu cập nhật InvStatistic với id: {}", id);
        try {
            return ResponseUtils.handlerSuccess(invAuditService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Lấy InvStatistic theo ID
     */
    @GetMapping("/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        log.info("Nhận yêu cầu lấy InvStatistic với id: {}", id);
        try {
            return ResponseUtils.handlerSuccess(invAuditService.findById(RequestContext.of(companyId, requester), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tìm kiếm InvStatistic với phân trang
     */
    @PostMapping("/search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody InvAuditSearch search,
            Pageable pageable) {
        log.info("Nhận yêu cầu tìm kiếm InvStatistic");
        try {
            Page<InvAuditResponse> response = invAuditService.search(RequestContext.of(companyId, requester), search, pageable);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Cập nhật số lượng kiểm kê cho một InvAuditDetail
     */
    @PutMapping("/detail/quantity")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> updateAuditQuantity(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody List<AuditQuantityRequest> requests) {
        try {
            return ResponseUtils.handlerSuccess(invAuditService.updateAuditQuantity(
                    RequestContext.of(companyId, requester), requests));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Cập nhật số lượng kiểm kê cho một InvAuditDetail
     */
    @PostMapping("/detail/cancel")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> cancelAuditItem(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody Map<String, Set<Long>> payload) {
        try {
            invAuditService.cancelAuditItem(RequestContext.of(companyId, requester), payload);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }


    /**
     * Lấy danh sách InvAuditDetail theo auditId
     */
    @PostMapping("/details/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getAuditDetails(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable("id") Long auditId,
            @RequestBody InvAuditDetailSearch search,
            Pageable pageable) {
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        try {
            return ResponseUtils.handlerSuccess(invAuditService.getAuditDetails(
                    RequestContext.of(companyId, requester),
                    auditId, search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }


}
