package com.xdp.inv.controller;

import com.xdp.inv.dto.request.LotPickRequest;
import com.xdp.inv.dto.request.LotExpiryAmendmentRequest;
import com.xdp.inv.dto.request.LotSplitRequest;
import com.xdp.inv.dto.request.LotTransferRequest;
import com.xdp.inv.dto.response.LotBasicResponse;
import com.xdp.inv.dto.response.LotExpiryAmendmentResponse;
import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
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
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "Lot", description = "Quản lý tồn theo lô, lịch sử lô, tách/chuyển lô và PICK theo lô")
@ApiResponses({
        @ApiResponse(responseCode = "400", description = "Dữ liệu hoặc trạng thái lô không hợp lệ"),
        @ApiResponse(responseCode = "404", description = "Không tìm thấy lô hoặc chứng từ liên quan"),
        @ApiResponse(responseCode = "500", description = "Lỗi xử lý nội bộ")
})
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
    @Operation(summary = "Tạo lô từ chứng từ kho",
            description = "Tạo LotMaster cho các dòng hợp lệ của InvHeader. Luồng duyệt thông thường tự gọi nghiệp vụ này.",
            responses = @ApiResponse(responseCode = "200", description = "Tạo lô thành công"))
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> createLotsFromInvHeader(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
            @RequestHeader("uid") String requester,
            @Parameter(description = "ID chứng từ kho", required = true)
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
                    + "để đồng bộ và lưu audit.",
            responses = @ApiResponse(responseCode = "200", description = "LotMaster sau cập nhật",
                    content = @Content(schema = @Schema(implementation = LotMaster.class))))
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
                    + "ghi lịch sử old/new/reason. Cho phép hạn cũ null và đặt hạn mới; không cho xóa hạn về null.",
            responses = @ApiResponse(responseCode = "200", description = "Kết quả điều chỉnh hạn dùng",
                    content = @Content(schema = @Schema(implementation = LotExpiryAmendmentResponse.class))))
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> amendExpiry(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "ID LotMaster") @PathVariable Long id,
            @Parameter(description = "Hạn sử dụng mới và lý do điều chỉnh", required = true)
            @Valid @RequestBody LotExpiryAmendmentRequest request) {
        try {
            return ResponseUtils.handlerSuccess(lotExpiryAmendmentService.amendByLotId(
                    RequestContext.of(cid, uid), id, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Xem chi tiết lô",
            responses = @ApiResponse(responseCode = "200", description = "Chi tiết LotMaster",
                    content = @Content(schema = @Schema(implementation = LotMasterDTO.class))))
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
    @Operation(summary = "Tách lô",
            description = "Giảm tồn lô nguồn và tạo các lô đích theo danh sách yêu cầu trong cùng transaction.",
            responses = @ApiResponse(responseCode = "200", description = "Kết quả tách lô",
                    content = @Content(schema = @Schema(type = "object",
                            additionalProperties = Schema.AdditionalPropertiesValue.TRUE))))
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
    @Operation(summary = "Chuyển số lượng giữa các lô",
            description = "Chuyển tồn từ lô nguồn sang lô đích và ghi lịch sử hai phía.",
            responses = @ApiResponse(responseCode = "200", description = "Chuyển lô thành công"))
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
    @Operation(summary = "Điều chỉnh số lượng lô",
            description = "Quantity dương làm tăng, quantity âm làm giảm; luôn ghi lịch sử điều chỉnh.",
            responses = @ApiResponse(responseCode = "200", description = "Điều chỉnh thành công"))
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> adjustLotQuantity(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
            @RequestHeader("uid") String requester,
            @Parameter(description = "ID LotMaster", required = true) @PathVariable Long lotId,
            @Parameter(description = "Số lượng điều chỉnh", required = true, example = "5")
            @RequestParam BigDecimal quantity,
            @Parameter(description = "Lý do điều chỉnh", required = true) @RequestParam String reason) {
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
    @Operation(summary = "Đóng lô",
            description = "Ngừng sử dụng lô nhưng giữ nguyên dữ liệu và lịch sử.",
            responses = @ApiResponse(responseCode = "200", description = "Đóng lô thành công"))
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> closeLot(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
            @RequestHeader("uid") String requester,
            @Parameter(description = "ID LotMaster", required = true) @PathVariable Long lotId,
            @Parameter(description = "Lý do đóng lô", required = true) @RequestParam String reason) {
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
    @Operation(summary = "Tìm lô theo chứng từ kho",
            responses = @ApiResponse(responseCode = "200", description = "Trang lô của chứng từ",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = LotMasterResponse.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> findLotsByInvHeader(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
            @RequestHeader("uid") String requester,
            @Parameter(description = "Điều kiện tìm kiếm lô", required = true)
            @RequestBody LotSearch search,
            @Parameter(description = "ID chứng từ kho", required = true)
            @PathVariable Long invHeaderId,
            @Parameter(description = "Phân trang và sắp xếp")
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
    @Operation(summary = "Tìm kiếm lô có phân trang",
            description = "Trả ID/mã/tên hàng hóa, nhà máy, kho, vị trí của lô. id/code là định danh và mã lô. "
                    + "Bộ ID/mã/tên danh mục luôn xuất hiện trong JSON; lô cấp kho trả locationId/locationCode/locationName null. "
                    + "locationName giữ cách hiển thị đường dẫn vị trí hiện tại. Danh mục được nối theo company và đúng kho/nhà máy. "
                    + "Kết quả vẫn áp dụng bộ lọc và quyền truy cập nhà máy; page bắt đầu từ 0, size là số dòng mỗi trang.",
            responses = @ApiResponse(responseCode = "200", description = "Trang kết quả lô",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = LotMasterResponse.class)))))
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
    @Operation(summary = "Tìm kiếm mở rộng LotMaster",
            responses = @ApiResponse(responseCode = "200", description = "Trang LotMasterDTO",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = LotMasterDTO.class)))))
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
    @Operation(summary = "Lấy tồn kho theo lô",
            description = "Tổng hợp tồn lô theo các chứng từ tham chiếu trong điều kiện tìm kiếm.",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách tồn theo lô",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = com.xdp.scm_inv.sdk.dto.LotInventoryDTO.class)))))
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
    @Operation(summary = "Đếm lô theo chứng từ kho",
            responses = @ApiResponse(responseCode = "200", description = "Object chứa trường count",
                    content = @Content(schema = @Schema(type = "object",
                            additionalProperties = Schema.AdditionalPropertiesValue.TRUE))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> countLotsByInvHeader(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
            @RequestHeader("uid") String requester,
            @Parameter(description = "ID chứng từ kho", required = true)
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
    @Operation(summary = "Xem lịch sử đầy đủ của lô",
            responses = @ApiResponse(responseCode = "200", description = "Trang lịch sử lô",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = LotHistory.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getLotHistory(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
            @RequestHeader("uid") String requester,
            @Parameter(description = "ID LotMaster", required = true)
            @PathVariable Long lotId,
            @Parameter(description = "Phân trang và sắp xếp")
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
    @Operation(summary = "Lấy lô khả dụng theo Item và kho",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách lô cơ bản",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = LotBasicResponse.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getLotsByItemIdAndWarehouseId(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
            @RequestHeader("uid") String requester,
            @Parameter(description = "Điều kiện Item, kho và vị trí", required = true)
            @RequestBody LotItemSearch search) {
        try {
            return ResponseUtils.handlerSuccess(lotService.getLotsByItemIdAndWarehouseId(RequestContext.of(companyId, requester), search));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/by-transaction")
    @Operation(summary = "Lấy lô theo điều kiện giao dịch",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách lô cơ bản",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = LotBasicResponse.class)))))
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
    @Operation(summary = "Tính phương án PICK theo lô",
            description = "Chọn lô theo chính sách xuất kho nhưng chưa trừ tồn thực tế.",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách lô được đề xuất",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = com.xdp.inv.dto.request.LotPickItem.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> calculateLotPick(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
            @RequestHeader("uid") String requester,
            @Parameter(description = "Yêu cầu tính phương án PICK", required = true)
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
    @Operation(summary = "Phê duyệt PICK theo lô",
            description = "Trừ tồn các lô đã được reserve cho chứng từ.",
            responses = @ApiResponse(responseCode = "200", description = "Kết quả phê duyệt PICK",
                    content = @Content(schema = @Schema(type = "object",
                            additionalProperties = Schema.AdditionalPropertiesValue.TRUE))))
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> approveLotPick(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
            @RequestHeader("uid") String requester,
            @Parameter(description = "ID chứng từ kho", required = true)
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
    @Operation(summary = "Hủy PICK theo lô",
            description = "Giải phóng lượng lô đã reserve nhưng chưa xuất.",
            responses = @ApiResponse(responseCode = "200", description = "Kết quả hủy PICK",
                    content = @Content(schema = @Schema(type = "object",
                            additionalProperties = Schema.AdditionalPropertiesValue.TRUE))))
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> cancelLotPick(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
            @RequestHeader("uid") String requester,
            @Parameter(description = "ID chứng từ kho", required = true)
            @PathVariable Long invHeaderId,
            @Parameter(description = "Lý do hủy PICK", required = true)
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
    @Operation(summary = "Xử lý PICK hết hạn",
            description = "Tìm và giải phóng các reservation PICK đã quá hạn.",
            responses = @ApiResponse(responseCode = "200", description = "Kết quả xử lý",
                    content = @Content(schema = @Schema(type = "object",
                            additionalProperties = Schema.AdditionalPropertiesValue.TRUE))))
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> processExpiredPicks(
            @Parameter(description = "ID company/tenant", required = true)
            @RequestHeader(value = "cid", defaultValue = "0") Long companyId,
            @Parameter(description = "ID người thực hiện", required = true)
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
