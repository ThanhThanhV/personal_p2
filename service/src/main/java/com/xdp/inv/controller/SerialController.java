package com.xdp.inv.controller;

import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialDetailsResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.serial.service.query.SerialQueryService;
import com.xdp.inv.serial.service.validation.SerialValidationResult;
import com.xdp.inv.serial.service.validation.SerialValidationService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springdoc.core.annotations.ParameterObject;

@RestController
@RequestMapping({"/wms/serial", "/serial"})
@RequiredArgsConstructor
@Slf4j
@Tag(
        name = "Quản lý serial",
        description = "Tra cứu, import và đối soát vòng đời serial của chứng từ kho GR, GI và TRANSFER")
public class SerialController {

    private final SerialQueryService serialQueryService;
    private final SerialValidationService serialValidationService;
    private final SerialFacade serialFacade;

    @PostMapping("/search-by-header")
    @Operation(
            summary = "Tra cứu serial theo chứng từ kho",
            description = "Lọc serial theo đầu phiếu, các dòng giao dịch và từ khóa. Kết quả được phân trang và giới hạn theo công ty trong header cid.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "Trang serial gắn với chứng từ kho",
                    content = @Content(schema = @Schema(implementation = SerialByHeaderResponse.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchByHeader(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestBody(required = false) SerialFilter filter,
            @ParameterObject Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialQueryService.searchByHeader(RequestContext.of(cid, uid), filter, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(
            summary = "Tra cứu danh sách serial",
            description = "Tìm kiếm serial theo mã serial, mã nhà cung cấp, vật tư, lô, site, kho và trạng thái master.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "Trang tổng hợp serial",
                    content = @Content(schema = @Schema(implementation = SerialSummaryResponse.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> search(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Search payload DTO") @RequestBody(required = false) SerialFilter filter,
            @ParameterObject Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialQueryService.search(RequestContext.of(cid, uid), filter, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/details")
    @Operation(
            summary = "Xem chi tiết vòng đời một serial",
            description = "Trả vị trí tồn hiện tại của serial và toàn bộ lịch sử giao dịch GR, GI, TRANSFER thuộc cùng công ty.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "Thông tin tồn hiện tại và lịch sử giao dịch của serial",
                    content = @Content(schema = @Schema(implementation = SerialDetailsResponse.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> details(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Serial master ID", example = "677134909626881") @RequestParam(required = false) Long serialId
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialQueryService.details(RequestContext.of(cid, uid), serialId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/import")
    @Operation(
            summary = "Import serial nhà cung cấp cho phiếu nhập kho",
            description = "Gán danh sách mã serial nhà cung cấp vào các slot serial DRAFT của phiếu GR. Payload phải chứa đầy đủ serial của các vật tư do nhà cung cấp cấp mã.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "Kết quả import serial",
                    content = @Content(schema = @Schema(implementation = ImportResult.class))))
    @ActionMapping(action = Permission.CREATE)
    public ResponseEntity<?> importData(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Goods receipt and supplier serial import payload") @RequestBody ImportSerials request
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialFacade.importData(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/test")
    @Operation(
            summary = "Đối soát serial theo chứng từ - API tương thích cũ",
            description = "API legacy chỉ đọc. Không tạo, cập nhật, phê duyệt hay hủy dữ liệu serial. Nên chuyển dần sang GET /serial/validate/{headerId}.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "Ảnh chụp đối soát serial của chứng từ",
                    content = @Content(schema = @Schema(implementation = SerialValidationResult.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> test(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Inventory header ID to validate", example = "677134909626880") @RequestBody(required = false) Long invHeaderId
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialValidationService.validate(
                    RequestContext.of(cid, uid), invHeaderId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/validate/{headerId}")
    @Operation(
            summary = "Đối soát serial theo chứng từ kho",
            description = "So sánh số lượng cần quản lý serial với master, history DRAFT/ACTIVE và tồn hiện tại. API chỉ đọc và không tự sửa dữ liệu lệch.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "Ảnh chụp đối soát serial của chứng từ",
                    content = @Content(schema = @Schema(implementation = SerialValidationResult.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> validate(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Inventory header ID to validate", example = "677134909626880") @PathVariable Long headerId
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialValidationService.validate(
                    RequestContext.of(cid, uid), headerId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
