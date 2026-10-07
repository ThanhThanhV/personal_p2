package com.xdp.inv.controller;

import com.xdp.inv.dto.request.AuditDetailRequest;
import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.inv.dto.request.InvAuditRequest;
import com.xdp.inv.dto.response.InvAuditResponse;
import com.xdp.inv.dto.search.InvAuditDetailSearch;
import com.xdp.inv.dto.search.InvAuditSearch;
import com.xdp.inv.service.InvAuditService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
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
    @io.swagger.v3.oas.annotations.Operation(summary = "Tạo phiếu kiểm kê theo kho/vị trí", description = "Nhà máy dùng vị trí bắt buộc locationCode/locationId của vị trí lá đúng kho, đúng cấp cấu hình. Nhà máy không dùng vị trí để trống location. Code/ID gửi cùng phải khớp. Mobile hỗ trợ cả code và ID.")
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
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            description = "Bộ lọc chi tiết kiểm kê; gửi {} để lấy mặc định. Ưu tiên ID trước mã ở từng cấp.",
            content = @io.swagger.v3.oas.annotations.media.Content(
                    schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = InvAuditDetailSearch.class),
                    examples = {
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Mặc định", value = "{}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp kho",
                                    value = "{\"storageScope\":\"WAREHOUSE\",\"warehouseCode\":\"NM0201NVLC\"}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp vị trí",
                                    value = "{\"storageScope\":\"LOCATION\",\"warehouseCode\":\"NM0201NVLC\",\"locationCode\":\"LOC-01\"}")
                    }))
    @PostMapping("/detail")
    @ActionMapping(action = ApplicationPermission.CREATE)
    @io.swagger.v3.oas.annotations.Operation(summary = "Lấy lô vào phạm vi kiểm kê", description = "allWarehouse chỉ lấy lô trong phạm vi header, gồm location nếu có. Chọn lô đích danh phải thuộc đúng phạm vi. Lô đã có trong phiếu không được tạo trùng khi gọi lại.")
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
    @io.swagger.v3.oas.annotations.Operation(summary = "Cập nhật phiếu kiểm kê", description = "Kiểm tra lại nhà máy/kho/vị trí. Không đổi phạm vi khi đã có dòng kiểm kê; xóa dòng cũ trước khi đổi. API update không đổi trạng thái workflow.")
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
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            description = "Bộ lọc chi tiết kiểm kê; gửi {} để lấy mặc định. Ưu tiên ID trước mã ở từng cấp.",
            content = @io.swagger.v3.oas.annotations.media.Content(
                    schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = InvAuditDetailSearch.class),
                    examples = {
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Mặc định", value = "{}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp kho",
                                    value = "{\"storageScope\":\"WAREHOUSE\",\"warehouseCode\":\"NM0201NVLC\"}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp vị trí",
                                    value = "{\"storageScope\":\"LOCATION\",\"warehouseCode\":\"NM0201NVLC\",\"locationCode\":\"LOC-01\"}")
                    }))
    @PostMapping("/search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @io.swagger.v3.oas.annotations.Operation(summary = "Tìm phiếu kiểm kê có phân trang", description = "Hỗ trợ locationId: -1 hoặc bỏ trống để không lọc; ID dương để lọc vị trí chính xác. Trả locationId/locationCode.")
    public ResponseEntity<?> search(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody InvAuditSearch search,
            @org.springdoc.core.annotations.ParameterObject Pageable pageable) {
        log.info("Nhận yêu cầu tìm kiếm InvStatistic");
        try {
            Page<InvAuditResponse> response = invAuditService.search(RequestContext.of(companyId, requester), search, pageable);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/count-task")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> countTask(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(invAuditService.countTask(RequestContext.of(cid, uid)));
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
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            description = "Bộ lọc chi tiết kiểm kê; gửi {} để lấy mặc định. Ưu tiên ID trước mã ở từng cấp.",
            content = @io.swagger.v3.oas.annotations.media.Content(
                    schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = InvAuditDetailSearch.class),
                    examples = {
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Mặc định", value = "{}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp kho",
                                    value = "{\"storageScope\":\"WAREHOUSE\",\"warehouseCode\":\"NM0201NVLC\"}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp vị trí",
                                    value = "{\"storageScope\":\"LOCATION\",\"warehouseCode\":\"NM0201NVLC\",\"locationCode\":\"LOC-01\"}")
                    }))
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
    @io.swagger.v3.oas.annotations.Operation(
            summary = "Tra cuu dong kiem ke theo pham vi kho/vi tri",
            description = "Bo loc JSON: siteId/siteCode, warehouseId/warehouseCode, locationId/locationCode, "
                    + "itemId/itemCode, lotId/lotCode. Moi cap uu tien ID; neu co ID thi bo qua ma cung cap. "
                    + "storageScope=WAREHOUSE chi lay lo co locationId NULL; LOCATION chi lay lo co du nha may/kho/vi tri hop le; "
                    + "bo trong hoac # lay ca hai. Site/kho/vi tri tim ma chinh xac; hang/lo tim chua ma. "
                    + "keyword tim ma/ten hang va ma lo, state/status loc trang thai. "
                    + "Tra ID/ma/ten nha may, kho, vi tri va ID/ma hang, lo theo lo thuc te. "
                    + "Hai API page nhan page/size; API /list tra toan bo ket qua.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            description = "Bộ lọc chi tiết kiểm kê; gửi {} để lấy mặc định. Ưu tiên ID trước mã ở từng cấp.",
            content = @io.swagger.v3.oas.annotations.media.Content(
                    schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = InvAuditDetailSearch.class),
                    examples = {
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Mặc định", value = "{}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp kho",
                                    value = "{\"storageScope\":\"WAREHOUSE\",\"warehouseCode\":\"NM0201NVLC\"}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp vị trí",
                                    value = "{\"storageScope\":\"LOCATION\",\"warehouseCode\":\"NM0201NVLC\",\"locationCode\":\"LOC-01\"}")
                    }))
    @PostMapping("/details/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getBySearch(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable("id") Long auditId,
            @RequestBody InvAuditDetailSearch search,
            @org.springdoc.core.annotations.ParameterObject Pageable pageable) {
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        try {
            return ResponseUtils.handlerSuccess(invAuditService.getBySearch(
                    RequestContext.of(companyId, requester),
                    auditId, search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @io.swagger.v3.oas.annotations.Operation(
            summary = "Tra cuu dong kiem ke theo pham vi kho/vi tri",
            description = "Bo loc JSON: siteId/siteCode, warehouseId/warehouseCode, locationId/locationCode, "
                    + "itemId/itemCode, lotId/lotCode. Moi cap uu tien ID; neu co ID thi bo qua ma cung cap. "
                    + "storageScope=WAREHOUSE chi lay lo co locationId NULL; LOCATION chi lay lo co du nha may/kho/vi tri hop le; "
                    + "bo trong hoac # lay ca hai. Site/kho/vi tri tim ma chinh xac; hang/lo tim chua ma. "
                    + "keyword tim ma/ten hang va ma lo, state/status loc trang thai. "
                    + "Tra ID/ma/ten nha may, kho, vi tri va ID/ma hang, lo theo lo thuc te. "
                    + "Hai API page nhan page/size; API /list tra toan bo ket qua.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            description = "Bộ lọc chi tiết kiểm kê; gửi {} để lấy mặc định. Ưu tiên ID trước mã ở từng cấp.",
            content = @io.swagger.v3.oas.annotations.media.Content(
                    schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = InvAuditDetailSearch.class),
                    examples = {
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Mặc định", value = "{}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp kho",
                                    value = "{\"storageScope\":\"WAREHOUSE\",\"warehouseCode\":\"NM0201NVLC\"}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp vị trí",
                                    value = "{\"storageScope\":\"LOCATION\",\"warehouseCode\":\"NM0201NVLC\",\"locationCode\":\"LOC-01\"}")
                    }))
    @PostMapping("/details/by-code/{auditCode}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable Code") @PathVariable("auditCode") String auditCode,
            @Parameter(description = "Payload Search") @RequestBody InvAuditDetailSearch search,
            @org.springdoc.core.annotations.ParameterObject Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(invAuditService.search(RequestContext.of(cid, uid), auditCode, search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @io.swagger.v3.oas.annotations.Operation(
            summary = "Tra cuu dong kiem ke theo pham vi kho/vi tri",
            description = "Bo loc JSON: siteId/siteCode, warehouseId/warehouseCode, locationId/locationCode, "
                    + "itemId/itemCode, lotId/lotCode. Moi cap uu tien ID; neu co ID thi bo qua ma cung cap. "
                    + "storageScope=WAREHOUSE chi lay lo co locationId NULL; LOCATION chi lay lo co du nha may/kho/vi tri hop le; "
                    + "bo trong hoac # lay ca hai. Site/kho/vi tri tim ma chinh xac; hang/lo tim chua ma. "
                    + "keyword tim ma/ten hang va ma lo, state/status loc trang thai. "
                    + "Tra ID/ma/ten nha may, kho, vi tri va ID/ma hang, lo theo lo thuc te. "
                    + "Hai API page nhan page/size; API /list tra toan bo ket qua.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            description = "Bộ lọc chi tiết kiểm kê; gửi {} để lấy mặc định. Ưu tiên ID trước mã ở từng cấp.",
            content = @io.swagger.v3.oas.annotations.media.Content(
                    schema = @io.swagger.v3.oas.annotations.media.Schema(implementation = InvAuditDetailSearch.class),
                    examples = {
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Mặc định", value = "{}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp kho",
                                    value = "{\"storageScope\":\"WAREHOUSE\",\"warehouseCode\":\"NM0201NVLC\"}"),
                            @io.swagger.v3.oas.annotations.media.ExampleObject(name = "Cấp vị trí",
                                    value = "{\"storageScope\":\"LOCATION\",\"warehouseCode\":\"NM0201NVLC\",\"locationCode\":\"LOC-01\"}")
                    }))
    @PostMapping("/details/{id}/list")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getByList(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable("id") Long auditId,
            @Parameter(description = "Payload Search") @RequestBody InvAuditDetailSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(invAuditService.getByList(RequestContext.of(cid, uid), auditId, search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/start-request/{id}")
    @ActionMapping(action = {Permission.CREATE, Permission.UPDATE, Permission.ADMIN})
    ResponseEntity<?> startRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Id of Locate") @RequestHeader(value = "Accept-Language", defaultValue = "vi") String locale,
            @Parameter(description = "Path Variable ID") @PathVariable(value = "id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(invAuditService.startRequest(RequestContext.of(cid, uid, locale), id));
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
            return ResponseUtils.handlerSuccess(invAuditService.cancelRequest(RequestContext.of(cid, uid), status, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/finish-request")
    @ActionMapping(action = {Permission.UPDATE, Permission.ADMIN})
    ResponseEntity<?> finishRequest(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param Status") @RequestParam(value = "status") Integer status,
            @Parameter(description = "Payload Request") @RequestBody WorkflowRequest request
    ) {
        try {
            invAuditService.finishRequest(RequestContext.of(cid, uid), status, request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/update-audit")
    @ActionMapping(action = {Permission.UPDATE, Permission.ADMIN})
    ResponseEntity<?> updateAudit(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param UpdateAudit") @RequestParam(value = "updateAudit", defaultValue = "true") boolean updateAudit,
            @Parameter(description = "Payload Request") @RequestBody WorkflowRequest request
    ) {
        try {
            invAuditService.updateAudit(RequestContext.of(cid, uid), updateAudit, request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/count-pending")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> countPending(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @Parameter(description = "Id of User") @RequestHeader String uid
    ) {
        try {
            return ResponseUtils.handlerSuccess(invAuditService.countPending(RequestContext.of(cid, uid)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
