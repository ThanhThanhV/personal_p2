package com.xdp.inv.mobile.controller;

import com.xdp.inv.mobile.dto.filter.InvAuditDetailMobileFilter;
import com.xdp.inv.mobile.dto.filter.InvAuditMobileFilter;
import com.xdp.inv.mobile.dto.request.AuditDetailMobileRequest;
import com.xdp.inv.mobile.dto.request.AuditQuantityMobileRequest;
import com.xdp.inv.mobile.dto.request.InvAuditMobileRequest;
import com.xdp.inv.mobile.dto.request.WorkflowMobileRequest;
import com.xdp.inv.mobile.dto.response.InvAuditMobileResponse;
import com.xdp.inv.mobile.service.InvAuditMobileService;
import com.xdp.inv.service.InvAuditService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Parameter;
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
@RequestMapping("/mobile/audit")
@RequiredArgsConstructor
@Slf4j
public class InvAuditMobileController {

    private final InvAuditMobileService invAuditMobileService;

    @PostMapping
    @ActionMapping(action = ApplicationPermission.CREATE)
    @io.swagger.v3.oas.annotations.Operation(summary = "Tạo phiếu kiểm kê theo kho/vị trí", description = "Nhà máy dùng vị trí bắt buộc locationCode/locationId của vị trí lá đúng kho, đúng cấp cấu hình. Nhà máy không dùng vị trí để trống location. Code/ID gửi cùng phải khớp. Mobile hỗ trợ cả code và ID.")
    public ResponseEntity<?> create(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody InvAuditMobileRequest request) {
        log.info("Nhận yêu cầu tạo InvStatistic");
        try {
            return ResponseUtils.handlerSuccess(
                    invAuditMobileService.create(RequestContext.of(companyId, requester), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @io.swagger.v3.oas.annotations.Operation(summary = "Cập nhật phiếu kiểm kê", description = "Kiểm tra lại nhà máy/kho/vị trí. Không đổi phạm vi khi đã có dòng kiểm kê; xóa dòng cũ trước khi đổi. API update không đổi trạng thái workflow.")
    public ResponseEntity<?> update(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id,
            @RequestBody InvAuditMobileRequest request) {
        log.info("Nhận yêu cầu cập nhật InvStatistic với id: {}", id);
        try {
            return ResponseUtils.handlerSuccess(
                    invAuditMobileService.update(RequestContext.of(companyId, requester), id, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long id) {
        log.info("Nhận yêu cầu lấy InvStatistic với id: {}", id);
        try {
            return ResponseUtils.handlerSuccess(
                    invAuditMobileService.findById(RequestContext.of(companyId, requester), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/details/{id}/list")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long auditId,
            @Parameter(description = "Payload Search") @RequestBody InvAuditDetailMobileFilter search
    ) {
        try {
            return ResponseUtils.handlerSuccess(
                    invAuditMobileService.getByList(RequestContext.of(cid, uid), auditId, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/detail/quantity")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> updateAuditQuantity(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody List<AuditQuantityMobileRequest> requests) {
        try {
            return ResponseUtils.handlerSuccess(
                    invAuditMobileService.updateAuditQuantity(
                    RequestContext.of(companyId, requester), requests));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @io.swagger.v3.oas.annotations.Operation(summary = "Tìm phiếu kiểm kê có phân trang", description = "Hỗ trợ locationId: -1 hoặc bỏ trống để không lọc; ID dương để lọc vị trí chính xác. Trả locationId/locationCode.")
    public ResponseEntity<?> search(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody InvAuditMobileFilter search,
            Pageable pageable) {
        log.info("Nhận yêu cầu tìm kiếm InvStatistic");
        try {
            Page<InvAuditMobileResponse> response = invAuditMobileService
                    .search(RequestContext.of(companyId, requester), search, pageable);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/details/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getBySearch(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable("id") Long auditId,
            @RequestBody InvAuditDetailMobileFilter search,
            Pageable pageable) {
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        try {
            return ResponseUtils.handlerSuccess(
                    invAuditMobileService.getBySearch(RequestContext.of(companyId, requester),
                            auditId, search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/detail/cancel")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> cancelAuditItem(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody Map<String, Set<Long>> payload) {
        try {
            invAuditMobileService.cancelAuditItem(RequestContext.of(companyId, requester), payload);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/cancel-request")
    @ActionMapping(action = {Permission.CANCEL, Permission.ADMIN})
    ResponseEntity<?> cancelRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param Status") @RequestParam(value = "status", required = false) Integer status,
            @Parameter(description = "Payload Request") @RequestBody WorkflowMobileRequest request
    ) {
        try {
            invAuditMobileService.cancelRequest(RequestContext.of(cid, uid), status, request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/start-request/{id}")
    @ActionMapping(action = {Permission.CREATE, Permission.UPDATE, Permission.ADMIN})
    ResponseEntity<?> startRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Locate") @RequestHeader(value = "Accept-Language", defaultValue = "vi") String locale,
            @Parameter(description = "Path Variable ID") @PathVariable(value = "id") Long id
    ) {
        try {
            invAuditMobileService.startRequest(RequestContext.of(cid, uid, locale), id);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/detail")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @io.swagger.v3.oas.annotations.Operation(summary = "Lấy lô vào phạm vi kiểm kê", description = "allWarehouse chỉ lấy lô trong phạm vi header, gồm location nếu có. Chọn lô đích danh phải thuộc đúng phạm vi. Lô đã có trong phiếu không được tạo trùng khi gọi lại.")
    public ResponseEntity<?> createDetail(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody AuditDetailMobileRequest request) {
        try {
            invAuditMobileService.createAuditDetail(RequestContext.of(companyId, requester), request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
