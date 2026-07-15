package com.xdp.inv.controller;

import com.xdp.inv.dto.request.DoSearchRequest;
import com.xdp.scm_inv.sdk.dto.pos.DoHeaderDTO;
import com.xdp.inv.model.pos.DoHeaderLog;
import com.xdp.inv.service.pos.PosService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.inv.utils.ApplicationPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("do-api")
@RequiredArgsConstructor
@Tag(name = "Delivery Order Integration API", description = "APIs for POS Delivery Order integration, logs and retry mechanism")
@Slf4j
public class DoApi {

    private final PosService posService;

    @PostMapping("search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(summary = "Search Delivery Orders including details and payments")
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestBody(required = false) DoSearchRequest req
    ) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<DoHeaderDTO> result = posService.searchDo(cid, req != null ? req : new DoSearchRequest(), pageable);
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @PostMapping("get-all")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(summary = "Get all Delivery Orders including details and payments (no pagination)")
    public ResponseEntity<?> getAll(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @RequestBody(required = false) DoSearchRequest req
    ) {
        try {
            return ResponseUtils.handlerSuccess(posService.getAllDo(cid, req != null ? req : new DoSearchRequest()));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("detail/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(summary = "Get Delivery Order by ID")
    public ResponseEntity<?> findByCompanyAndId(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @Parameter(description = "Id of User") @RequestHeader String uid,
            @PathVariable(value = "id") Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(posService.getById(cid, id, uid));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("logs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(summary = "Get Delivery Order integration logs")
    public ResponseEntity<?> getLogs(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @RequestParam(required = false) String processingStatus,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        try {
            Pageable pageable = PageRequest.of(page, size);
            Page<DoHeaderLog> result = posService.filterLogs(cid, processingStatus, state, search, pageable);
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    @GetMapping("log-detail/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    @Operation(summary = "Get Delivery Order log detail by ID")
    public ResponseEntity<?> getLogDetail(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @Parameter(description = "Id of User") @RequestHeader String uid,
            @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(posService.getLogDetail(cid, uid, id));
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    /**
     * Phê duyệt danh sách DO và kích hoạt Kafka event để xử lý kho / hóa đơn / thanh toán.
     * Thay thế cho việc gửi Kafka ngay trong create().
     */
    @PostMapping("approve")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @Operation(summary = "Approve Delivery Orders", description = "Phê duyệt đơn hàng POS và bắn Kafka event để xử lý kho / hóa đơn / thanh toán")
    public ResponseEntity<?> approve(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @Parameter(description = "Id of User") @RequestHeader String uid,
            @RequestBody List<Long> doIds
    ) {
        try {
            posService.approve(cid, uid, doIds);
            return ResponseUtils.handlerSuccess("Approved successfully");
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }

    /**
     * Retry các luồng tích hợp đang lỗi.
     * Hệ thống tự detect flag theo warehouseStatus/invoiceStatus/paymentStatus/bomStatus = ERROR.
     */
    @PostMapping("retry")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    @Operation(summary = "Retry failed POS integration flows", description = "Tự động retry các luồng kho/hóa đơn/thanh toán/BOM đang ERROR cho danh sách DO")
    public ResponseEntity<?> retry(
            @Parameter(description = "Id of Company") @RequestHeader Long cid,
            @Parameter(description = "Id of User") @RequestHeader String uid,
            @RequestBody List<Long> doIds
    ) {
        try {
            posService.retryIntegration(cid, uid, doIds);
            return ResponseUtils.handlerSuccess("Retry sent");
        } catch (Exception ex) {
            return ResponseUtils.handlerException(ex);
        }
    }
}
