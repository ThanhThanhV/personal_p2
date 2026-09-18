package com.xdp.inv.controller;

import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialDetailsResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.dto.request.SerialMergeRequest;
import com.xdp.inv.dto.request.SerialReplacementRequest;
import com.xdp.inv.dto.request.SerialSplitRequest;
import com.xdp.inv.dto.response.SerialTransformationResponse;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.serial.query.SerialQueryHandler;
import com.xdp.inv.serial.validation.SerialValidationHandler;
import com.xdp.inv.serial.validation.SerialValidationResult;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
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
@RequestMapping("/serial")
@RequiredArgsConstructor
@Slf4j
@Tag(
        name = "Quản lý serial",
        description = "Tra cứu, import và đối soát vòng đời serial của GR, GI, GI-RET, TRANSFER, ADJ-IN và ADJ-OUT")
public class SerialController {

    private final SerialQueryHandler serialQueryHandler;
    private final SerialValidationHandler serialValidationHandler;
    private final SerialFacade serialFacade;

    @PostMapping("/search-by-header")
    @Operation(
            summary = "Tra cứu serial theo chứng từ kho",
            description = "Lọc theo đầu phiếu, dòng giao dịch, vật tư, lô, site, kho, vị trí, nhiều nguồn serial, nhiều trạng thái, nhiều loại giao dịch và thời gian. Kết quả trả đủ code/name nguồn và đích để UI hiển thị trực tiếp, được phân trang và giới hạn theo công ty trong header cid.",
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
            return ResponseUtils.handlerSuccess(serialQueryHandler.searchByHeader(RequestContext.of(cid, uid), filter, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/search")
    @Operation(
            summary = "Tra cứu danh sách serial",
            description = "Tìm gần đúng theo mã serial, mã nhà cung cấp hoặc mã vật tư; lọc site, kho, vị trí, lô, nhiều nguồn serial, nhiều trạng thái master và nhiều trạng thái vòng đời. Kết quả trả đủ ID/code/name của vị trí tồn hiện tại để UI hiển thị trực tiếp.",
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
            return ResponseUtils.handlerSuccess(serialQueryHandler.search(RequestContext.of(cid, uid), filter, pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/details")
    @Operation(
            summary = "Xem chi tiết vòng đời một serial",
            description = "Trả master, vật tư, vị trí tồn hiện tại, lịch sử GR/GI/GI-RET/TRANSFER/ADJ-IN/ADJ-OUT và quan hệ REPLACE/SPLIT/MERGE. Các danh mục trả kèm ID/code/name và luôn giới hạn theo công ty trong header cid.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "Thông tin tồn hiện tại và lịch sử giao dịch của serial",
                    content = @Content(schema = @Schema(implementation = SerialDetailsResponse.class))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> details(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Serial master ID", example = "677134909626881", required = true) @RequestParam Long serialId
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialQueryHandler.details(RequestContext.of(cid, uid), serialId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/import")
    @Operation(
            summary = "Import serial nhà cung cấp cho phiếu nhập kho",
            description = "Mỗi dòng payload mới truyền checkId, itemCode và supplierSerialCode; serialCode nội bộ luôn được backend sinh bằng MD GenCode. Lỗi thuộc dòng được trả tại errors.rows với key đúng checkId; nếu thiếu checkId sẽ fallback id hoặc số thứ tự 1..n. Lỗi request/header/hạ tầng không quy được về dòng sẽ trả lỗi trực tiếp. Import là atomic: có lỗi dòng thì không cấp mã và không ghi dữ liệu. Không truyền headerId để tạo trước master supplier DRAFT. Truyền headerId để gắn vào phiếu GR hoặc ADJ-IN: master có sẵn được tái sử dụng, mã supplier mới được tạo và claim trong cùng transaction. Trường serialCode chỉ còn là alias deprecated để tương thích UI cũ.",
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
            return ResponseUtils.handlerSuccess(serialValidationHandler.validate(
                    RequestContext.of(cid, uid), invHeaderId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/export")
    @Operation(
            summary = "Xuất danh sách serial",
            description = "Xuất toàn bộ serial thỏa bộ lọc của màn hình; có thể truyền serialIds để chỉ xuất các dòng được chọn. Kết quả không phân trang và không chạy truy vấn đếm.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "Danh sách serial dùng để tạo tệp Excel",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = SerialSummaryResponse.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> export(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Export filter payload DTO") @RequestBody(required = false) SerialFilter filter
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialQueryHandler.export(
                    RequestContext.of(cid, uid), filter));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/export-by-header")
    @Operation(
            summary = "Xuất lịch sử serial theo chứng từ",
            description = "Xuất toàn bộ lịch sử serial thỏa bộ lọc chứng từ, giao dịch, thời gian và vị trí nguồn/đích; có thể truyền serialIds để chỉ xuất các dòng được chọn.",
            responses = @ApiResponse(
                    responseCode = "200",
                    description = "Danh sách lịch sử serial dùng để tạo tệp Excel",
                    content = @Content(array = @ArraySchema(
                            schema = @Schema(implementation = SerialByHeaderResponse.class)))))
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> exportByHeader(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Header serial export filter payload DTO") @RequestBody(required = false) SerialFilter filter
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialQueryHandler.exportByHeader(
                    RequestContext.of(cid, uid), filter));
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
            return ResponseUtils.handlerSuccess(serialValidationHandler.validate(
                    RequestContext.of(cid, uid), headerId));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/replace")
    @Operation(
            summary = "Đổi serial hoặc thay thế thiết bị",
            description = "Thay một serial đang có trong kho bằng serial mới của cùng vật tư, giữ nguyên lô/site/kho/vị trí và ghi quan hệ hai chiều. Toàn bộ thay đổi chạy trong một transaction.",
            responses = @ApiResponse(responseCode = "200", description = "Kết quả thay thế serial",
                    content = @Content(schema = @Schema(implementation = SerialTransformationResponse.class))))
    @ActionMapping(action = Permission.CREATE)
    public ResponseEntity<?> replace(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Serial replacement payload DTO") @RequestBody SerialReplacementRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialFacade.replace(
                    RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/split")
    @Operation(
            summary = "Ghi nhận tách sản phẩm có serial",
            description = "Liên kết một serial nguồn đã được GI/ADJ-OUT đưa ra khỏi tồn với tối thiểu hai serial đích đã được GR/ADJ-IN đưa vào tồn. API không tự thay đổi số lượng hoặc giá kho.",
            responses = @ApiResponse(responseCode = "200", description = "Kết quả ghi nhận tách serial",
                    content = @Content(schema = @Schema(implementation = SerialTransformationResponse.class))))
    @ActionMapping(action = Permission.CREATE)
    public ResponseEntity<?> split(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Serialized product split payload DTO") @RequestBody SerialSplitRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialFacade.split(
                    RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/merge")
    @Operation(
            summary = "Ghi nhận gộp sản phẩm có serial",
            description = "Liên kết tối thiểu hai serial nguồn đã được GI/ADJ-OUT đưa ra khỏi tồn với một serial đích đã được GR/ADJ-IN đưa vào tồn. API không tự thay đổi số lượng hoặc giá kho.",
            responses = @ApiResponse(responseCode = "200", description = "Kết quả ghi nhận gộp serial",
                    content = @Content(schema = @Schema(implementation = SerialTransformationResponse.class))))
    @ActionMapping(action = Permission.CREATE)
    public ResponseEntity<?> merge(
            @Parameter(description = "Id of Company", example = "137") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Serialized product merge payload DTO") @RequestBody SerialMergeRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(serialFacade.merge(
                    RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }
}
