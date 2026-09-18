package com.xdp.inv.controller;

import com.xdp.inv.dto.request.LotPickRequest;
import com.xdp.inv.dto.request.LotExpiryAmendmentRequest;
import com.xdp.inv.dto.request.LotSplitRequest;
import com.xdp.inv.dto.request.LotTransferRequest;
import com.xdp.inv.dto.search.LotItemSearch;
import com.xdp.scm_inv.sdk.dto.search.LotSearch;
import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.inv.service.GoodsIssueService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.LotExpiryAmendmentService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/lot")
@RequiredArgsConstructor
@Slf4j
public class LotController {

    private final LotService lotService;
    private final GoodsIssueService goodsIssueService;
    private final LotExpiryAmendmentService lotExpiryAmendmentService;

    /**
     * Tạo lot từ invHeader
     *
     * @param invHeaderId ID của invHeader
     * @return Response chi tiết về lot đã tạo hoặc error
     */
    @PostMapping("/create/{invHeaderId}")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> createLotsFromInvHeader(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long invHeaderId) {
        log.info("Nhận yêu cầu tạo lot từ invHeader: {}", invHeaderId);
        try {
            lotService.createLotsFromInvHeader(RequestContext.of(companyId, requester), invHeaderId);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Cập nhật thông tin vị trí kỹ thuật của LotMaster",
            description = "Không cho phép thay receiverDate/expiredDate. Hạn sử dụng của lô MANUAL đã nhập "
                    + "phải điều chỉnh qua PATCH /lot/{id}/expiry hoặc PATCH /lot-catalog/{catalogId}/expiry "
                    + "để đồng bộ và lưu audit.")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id,
            @Parameter(description = "Payload DTO") @RequestBody LotMasterDTO dto
    ) {
        try {
            return ResponseUtils.handlerSuccess(lotService.update(RequestContext.of(cid, uid), id, dto));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PatchMapping("/{id}/expiry")
    @Operation(summary = "Điều chỉnh hạn sử dụng từ LotMaster",
            description = "Chỉ áp dụng cho lô MANUAL đã liên kết Lot Catalog. Dùng chung nghiệp vụ với "
                    + "PATCH /lot-catalog/{catalogId}/expiry: cập nhật nguyên tử cả LotMaster và Catalog, "
                    + "ghi lịch sử old/new/reason. Cho phép hạn cũ null và đặt hạn mới; không cho xóa hạn về null.")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> amendExpiry(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "ID LotMaster") @PathVariable Long id,
            @Valid @RequestBody LotExpiryAmendmentRequest request) {
        try {
            return ResponseUtils.handlerSuccess(lotExpiryAmendmentService.amendByLotId(
                    RequestContext.of(cid, uid), id, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findById(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable ID") @PathVariable Long id
    ) {
        try {
            return ResponseUtils.handlerSuccess(lotService.findById(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tách lot thành nhiều lot nhỏ hơn
     *
     * @param requests Thông tin tách lot
     * @return Response chi tiết về việc tách lot
     */
    @PostMapping("/split")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> splitLots(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param Show Error") @RequestParam(value = "showError", defaultValue = "false") boolean showError,
            @Parameter(description = "Payload Request") @RequestBody List<LotSplitRequest> requests
    ) {
        try {
            return ResponseUtils.handlerSuccess(lotService.splitLots(RequestContext.of(cid, uid), showError, requests));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Merge nhiều lot thành một lot duy nhất
     *
     * @param request Thông tin merge lot
     * @return Response chi tiết về việc merge lot
     */
    @PostMapping("/transfer")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> transferLots(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Request") @RequestBody LotTransferRequest request
    ) {
        try {
            lotService.transferLots(RequestContext.of(cid, uid), request);
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Điều chỉnh số lượng của lot
     *
     * @param lotId    ID của lot cần điều chỉnh
     * @param quantity Số lượng điều chỉnh (dương = tăng, âm = giảm)
     * @param reason   Lý do điều chỉnh
     * @return Response thành công hoặc lỗi
     */
    @PostMapping("/{lotId}/adjust")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> adjustLotQuantity(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long lotId,
            @RequestParam BigDecimal quantity,
            @RequestParam String reason) {
        log.info("Nhận yêu cầu điều chỉnh lot: {} với số lượng: {}, lý do: {}", lotId, quantity, reason);
        try {
            lotService.adjustLotQuantity(RequestContext.of(companyId, requester), lotId, quantity, reason);
            return ResponseUtils.handlerSuccess("Đã điều chỉnh lot thành công");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Đóng lot
     *
     * @param lotId  ID của lot cần đóng
     * @param reason Lý do đóng lot
     * @return Response thành công hoặc lỗi
     */
    @PostMapping("/{lotId}/close")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> closeLot(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long lotId,
            @RequestParam String reason) {
        log.info("Nhận yêu cầu đóng lot: {} với lý do: {}", lotId, reason);
        try {
            lotService.closeLot(RequestContext.of(companyId, requester), lotId, reason);
            return ResponseUtils.handlerSuccess("Đã đóng lot thành công");
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tìm kiếm tất cả lot theo invHeader
     *
     * @param invHeaderId ID của invHeader
     * @return Response chi tiết về danh sách lot
     */
    @PostMapping("/inv-header/{invHeaderId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findLotsByInvHeader(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotSearch search,
            @PathVariable Long invHeaderId,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(lotService.findLotsByInvHeader(RequestContext.of(companyId, requester), invHeaderId, search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }


    /**
     * Tìm kiếm tất cả
     *
     * @return Response chi tiết về danh sách lot
     */
    @PostMapping("/search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @Valid @RequestBody LotSearch search,
            @Parameter(description = "Pageable") Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(lotService.search(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search-extra")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchExtra(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody LotSearch search,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(lotService.searchExtra(RequestContext.of(cid, uid), search, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/lot-inventory")
    @ActionMapping(action = Permission.VIEW)
    ResponseEntity<?> getLotInventory(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody LotSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(lotService.getLotInventory(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Đếm số lượng lot theo invHeader
     *
     * @param invHeaderId ID của invHeader
     * @return Response chứa số lượng lot
     */
    @GetMapping("/count/by-inv-header/{invHeaderId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> countLotsByInvHeader(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long invHeaderId) {
        log.info("Nhận yêu cầu đếm lot theo invHeader: {}", invHeaderId);
        try {
            Long count = lotService.countLotsByInvHeader(RequestContext.of(companyId, requester), invHeaderId);
            return ResponseUtils.handlerSuccess(Map.of("count", count));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Lấy lịch sử đầy đủ của một lot
     *
     * @param lotId ID của lot
     * @return Danh sách LotDetail theo thứ tự thời gian
     */
    @GetMapping("/history/{lotId}")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getLotHistory(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long lotId,
            Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(lotService.getLotFullHistory(RequestContext.of(companyId, requester), lotId, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Lấy toàn bộ lot theo itemId và warehouseId
     *
     * @return Danh sách lot
     */
    @PostMapping("/item/search")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getLotsByItemIdAndWarehouseId(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotItemSearch search) {
        try {
            return ResponseUtils.handlerSuccess(lotService.getLotsByItemIdAndWarehouseId(RequestContext.of(companyId, requester), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/by-transaction")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getLotsByTransaction(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Payload Search") @RequestBody LotTransactionSearch search
    ) {
        try {
            return ResponseUtils.handlerSuccess(lotService.getLotsByTransaction(RequestContext.of(cid, uid), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Tính toán PICK lot cho đơn mua hàng
     *
     * @param request Thông tin yêu cầu PICK lot
     * @return Response chứa kết quả tính toán PICK lot
     */
    @PostMapping("/pick/calculate")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> calculateLotPick(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @RequestBody LotPickRequest request) {
        try {
            return ResponseUtils.handlerSuccess(goodsIssueService.calculateLotPick(RequestContext.of(companyId, requester), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Phê duyệt PICK - trừ thực tế số lượng lot
     *
     * @param invHeaderId ID của invHeader
     * @return Response chứa kết quả phê duyệt
     */
    @PostMapping("/pick/approve/{invHeaderId}")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> approveLotPick(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long invHeaderId) {
        log.info("Nhận yêu cầu phê duyệt PICK cho invHeader: {}", invHeaderId);
        try {
            Map<String, Object> response = lotService.approveLotPick(RequestContext.of(companyId, requester), invHeaderId);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Hủy PICK - giải phóng lot đã reserve
     *
     * @param invHeaderId ID của invHeader
     * @param reason      Lý do hủy
     * @return Response chứa kết quả hủy
     */
    @PostMapping("/pick/cancel/{invHeaderId}")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> cancelLotPick(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester,
            @PathVariable Long invHeaderId,
            @RequestParam String reason) {
        log.info("Nhận yêu cầu hủy PICK cho invHeader: {}, lý do: {}", invHeaderId, reason);
        try {
            Map<String, Object> response = lotService.cancelLotPick(RequestContext.of(companyId, requester), invHeaderId, reason);
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    /**
     * Xử lý PICK hết hạn - tự động hủy các PICK đã hết hạn
     *
     * @return Response chứa kết quả xử lý
     */
    @PostMapping("/pick/process-expired")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> processExpiredPicks(
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @RequestHeader("uid") String requester) {
        log.info("Nhận yêu cầu xử lý PICK hết hạn");
        try {
            Map<String, Object> response = lotService.processExpiredPicks(RequestContext.of(companyId, requester));
            return ResponseUtils.handlerSuccess(response);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
