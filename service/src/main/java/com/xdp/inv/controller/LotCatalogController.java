package com.xdp.inv.controller;

import com.xdp.inv.dto.request.LotCatalogRequest;
import com.xdp.inv.dto.request.LotExpiryAmendmentRequest;
import com.xdp.inv.dto.response.EligibleLotCatalogResponse;
import com.xdp.inv.dto.response.LotCatalogResponse;
import com.xdp.inv.service.LotCatalogManagementService;
import com.xdp.inv.service.LotExpiryAmendmentService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/lot-catalog")
@RequiredArgsConstructor
@Tag(name = "Lot Catalog",
        description = "Danh mục mã lô thủ công. Binding Item/Site/Warehouse/Location do hệ thống tự ghi nhận khi phát sinh nghiệp vụ.")
public class LotCatalogController {

    private final LotCatalogManagementService service;
    private final LotExpiryAmendmentService expiryAmendmentService;

    @PostMapping
    @Operation(summary = "Tạo mã lô thủ công",
            description = "Mã duy nhất trong company. Hiệu lực theo [validFrom, validTo); các mã khác nhau được phép trùng thời gian. "
                    + "Chỉ tạo ở DRAFT hoặc ACTIVE; không xóa catalog, dùng CLOSED/INACTIVE để kết thúc sử dụng.",
            responses = @ApiResponse(responseCode = "200", description = "Mã lô vừa tạo",
                    content = @Content(schema = @Schema(implementation = LotCatalogResponse.class))))
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> create(
            @Parameter(description = "ID company/tenant", required = true) @RequestHeader(name = "cid") Long cid,
            @Parameter(description = "ID người tạo", required = true) @RequestHeader(name = "uid") String uid,
            @Valid @RequestBody LotCatalogRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.create(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Cập nhật mã lô thủ công",
            description = "DRAFT có thể chuyển ACTIVE/INACTIVE; ACTIVE có thể chuyển CLOSED/INACTIVE. "
                    + "Sau lần sử dụng đầu tiên không được đổi code, hiệu lực, thời điểm sản xuất hoặc hết hạn.",
            responses = @ApiResponse(responseCode = "200", description = "Mã lô sau cập nhật",
                    content = @Content(schema = @Schema(implementation = LotCatalogResponse.class))))
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> update(@RequestHeader(name = "cid") Long cid,
                                    @RequestHeader(name = "uid") String uid,
                                    @PathVariable Long id,
                                    @Valid @RequestBody LotCatalogRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.update(RequestContext.of(cid, uid), id, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/{id}")
    @Operation(summary = "Xem chi tiết mã lô thủ công",
            responses = @ApiResponse(responseCode = "200", description = "Chi tiết mã lô",
                    content = @Content(schema = @Schema(implementation = LotCatalogResponse.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> get(@RequestHeader(name = "cid") Long cid,
                                 @RequestHeader(name = "uid", defaultValue = "system") String uid,
                                 @PathVariable Long id) {
        try {
            return ResponseUtils.handlerSuccess(service.get(RequestContext.of(cid, uid), id));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PatchMapping("/{id}/expiry")
    @Operation(summary = "Điều chỉnh hạn sử dụng của lô đã nhập kho",
            description = "Cập nhật nguyên tử lot_catalog.expiredAt và lot_master.expiredDate, "
                    + "đồng thời ghi lịch sử old/new/reason. Cho phép hạn cũ null và đặt hạn mới; "
                    + "không cho xóa hạn về null. Không dùng PUT LotMaster để sửa ngày.")
    @ActionMapping(action = ApplicationPermission.UPDATE)
    public ResponseEntity<?> amendExpiry(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid") String uid,
            @PathVariable Long id,
            @Valid @RequestBody LotExpiryAmendmentRequest request) {
        try {
            return ResponseUtils.handlerSuccess(expiryAmendmentService.amend(
                    RequestContext.of(cid, uid), id, request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping
    @Operation(summary = "Tìm danh mục mã lô thủ công",
            description = "Tìm theo code/name và một hoặc nhiều state/status trong company, có phân trang. "
                    + "Giữ state/status đơn để tương thích API cũ; dùng states/statuses khi UI chọn nhiều.")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(@RequestHeader(name = "cid") Long cid,
                                    @RequestHeader(name = "uid", defaultValue = "system") String uid,
                                    @RequestParam(required = false) String keyword,
                                    @Parameter(description = "Một trạng thái nghiệp vụ (tương thích cách gọi cũ)")
                                    @RequestParam(required = false) String state,
                                    @Parameter(description = "Nhiều trạng thái nghiệp vụ; hỗ trợ lặp tham số hoặc phân tách bằng dấu phẩy",
                                            example = "ACTIVE,DRAFT")
                                    @RequestParam(required = false) List<String> states,
                                    @Parameter(description = "Một trạng thái bản ghi (tương thích cách gọi cũ)")
                                    @RequestParam(required = false) Integer status,
                                    @Parameter(description = "Nhiều trạng thái bản ghi; hỗ trợ lặp tham số hoặc phân tách bằng dấu phẩy",
                                            example = "1,0")
                                    @RequestParam(required = false) List<Integer> statuses,
                                    Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(service.search(
                    RequestContext.of(cid, uid), keyword, state, states, status, statuses, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/eligible")
    @Operation(summary = "Lấy các mã lô được phép chọn cho một dòng nhập kho",
            description = "Chỉ trả dữ liệu khi Item đang bật useManualLot. Không truyền locationId: UNUSED/MATCHED "
                    + "theo Item–Site–Warehouse. Có locationId: UNUSED/WAREHOUSE_MATCHED/LOCATION_MATCHED; "
                    + "mã bind ở bộ Item–Site–Warehouse khác bị loại.",
            responses = @ApiResponse(responseCode = "200", description = "Danh sách lô hợp lệ",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = EligibleLotCatalogResponse.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> eligible(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "ID Item", required = true) @RequestParam Long itemId,
            @Parameter(description = "ID Site", required = true) @RequestParam Long siteId,
            @Parameter(description = "ID Warehouse", required = true) @RequestParam Long warehouseId,
            @Parameter(description = "ID Location tùy chọn. Có giá trị thì kết quả phân biệt khớp cấp Warehouse/Location")
            @RequestParam(required = false) Long locationId,
            @Parameter(description = "Thời điểm nghiệp vụ dùng kiểm tra [validFrom, validTo)",
                    example = "2026-09-15T08:30:00Z", required = true)
            @RequestParam Instant businessTime) {
        try {
            return ResponseUtils.handlerSuccess(service.eligible(
                    RequestContext.of(cid, uid), itemId, siteId, warehouseId, locationId, businessTime));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
