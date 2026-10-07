package com.xdp.inv.report.shift_handover.controller;

import com.xdp.inv.report.shift_handover.dto.*;
import com.xdp.inv.report.shift_handover.service.ShiftHandoverReportService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.*;
import io.swagger.v3.oas.annotations.media.*;
import io.swagger.v3.oas.annotations.responses.*;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

// API báo cáo biến động kho trong ca, hỗ trợ lọc, phân trang và xuất dữ liệu chi tiết.
// Context cid/uid theo convention chung, filter không có trường companyId để đổi tenant từ body.
@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/report-v2")
@Tag(name = "Bàn giao ca", description = "Biến động đã ghi sổ trong ca, người tạo, vị trí, kiểm kê và LSX")
public class ShiftHandoverReportController {
    private final ShiftHandoverReportService service;

    @PostMapping("/shift-handover")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Tìm báo cáo bàn giao ca",
            description = "Ca [fromDate,toDate): lấy đầu, không lấy mốc cuối. GR/GI, điều chỉnh mọi nguồn, "
                    + "chuyển kho và tách/gộp; lượng tăng dương/giảm âm, hủy đảo dấu. Phân trang theo dòng chi tiết, không theo phiếu.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Thành công", content = @Content(schema = @Schema(implementation = ShiftHandoverReportResponse.class))),
            @ApiResponse(responseCode = "400", description = "Thiếu/sai company, kỳ ca, sort hoặc phân trang"),
            @ApiResponse(responseCode = "500", description = "Lỗi query/mapping")
    })
    public ResponseEntity<?> search(
            @Parameter(description = "ID công ty theo context phân quyền", required = true, example = "137")
            @RequestHeader(name = "cid") Long companyId,
            @Parameter(description = "Người thực hiện", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String requester,
            @Parameter(description = "Trang từ 0", example = "0")
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Số dòng chi tiết, từ 1 đến 500", example = "50")
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(500) int size,
            @Parameter(description = "Cột sắp xếp; mặc định số lượng giảm dần")
            @RequestParam(name = "sort", defaultValue = "QUANTITY") ShiftHandoverReportSort sort,
            @Parameter(description = "Chiều sort", schema = @Schema(allowableValues = {"ASC", "DESC"}))
            @RequestParam(name = "direction", defaultValue = "DESC") String direction,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    description = "Thời điểm có múi giờ bắt buộc; ví dụ ca 06:00–14:00 ngày 07/10/2026",
                    content = @Content(schema = @Schema(implementation = ShiftHandoverReportRequest.class),
                            examples = @ExampleObject(value = "{\"fromDate\":\"2026-10-07T06:00:00+07:00\",\"toDate\":\"2026-10-07T14:00:00+07:00\",\"warehouseCodes\":[\"WH-01\"]}")))
            @Valid @RequestBody ShiftHandoverReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(companyId, requester),
                    request, page, size, sort, direction));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/shift-handover/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Export toàn bộ bàn giao ca",
            description = "Ca [fromDate,toDate): lấy đầu, không lấy mốc cuối. GR/GI, điều chỉnh mọi nguồn, "
                    + "chuyển kho và tách/gộp; lượng tăng dương/giảm âm, hủy đảo dấu. Export trả toàn bộ dòng như search, chưa tạo tệp Excel.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Thành công", content = @Content(array = @ArraySchema(schema = @Schema(implementation = ShiftHandoverReportRow.class)))),
            @ApiResponse(responseCode = "400", description = "Thiếu/sai company, kỳ ca, sort hoặc phân trang"),
            @ApiResponse(responseCode = "500", description = "Lỗi query/mapping")
    })
    public ResponseEntity<?> export(
            @Parameter(description = "ID công ty theo context phân quyền", required = true, example = "137")
            @RequestHeader(name = "cid") Long companyId,
            @Parameter(description = "Người thực hiện", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String requester,
            @Parameter(description = "Cột sắp xếp; mặc định số lượng giảm dần")
            @RequestParam(name = "sort", defaultValue = "QUANTITY") ShiftHandoverReportSort sort,
            @Parameter(description = "Chiều sort", schema = @Schema(allowableValues = {"ASC", "DESC"}))
            @RequestParam(name = "direction", defaultValue = "DESC") String direction,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    description = "Thời điểm có múi giờ bắt buộc; ví dụ ca 06:00–14:00 ngày 07/10/2026",
                    content = @Content(schema = @Schema(implementation = ShiftHandoverReportRequest.class),
                            examples = @ExampleObject(value = "{\"fromDate\":\"2026-10-07T06:00:00+07:00\",\"toDate\":\"2026-10-07T14:00:00+07:00\",\"warehouseCodes\":[\"WH-01\"]}")))
            @Valid @RequestBody ShiftHandoverReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.export(RequestContext.of(companyId, requester),
                    request, sort, direction));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/shift-handover/options/{level}")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Chọn nhiều khu vực, kệ hoặc hàng vị trí",
            description = "ZONE: truyền warehouseIds/Codes; RACK: truyền zoneIds/Codes; CELL (hoặc ROW): truyền rackIds/Codes. "
                    + "Có thể kết hợp nhà máy/kho/khu/kệ; rỗng không lọc. Dữ liệu cùng công ty, phân trang từ 0.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Trang danh mục gồm content, page, pageSize và total",
                    content = @Content(schema = @Schema(implementation = com.xdp.lib.dto.PageResponse.class))),
            @ApiResponse(responseCode = "400", description = "Cấp vị trí hoặc phân trang không hợp lệ")
    })
    public ResponseEntity<?> locationOptions(
            @Parameter(description = "ID công ty", required = true) @RequestHeader("cid") Long companyId,
            @Parameter(description = "Người thực hiện") @RequestHeader(name = "uid", defaultValue = "system") String requester,
            @Parameter(description = "ZONE=khu vực, RACK=kệ, CELL=ô/hàng vị trí; ROW cùng cấp")
            @PathVariable("level") ShiftHandoverLocationLevel level,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(500) int size,
            @Valid @RequestBody ShiftHandoverLocationOptionsRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.locationOptions(
                    RequestContext.of(companyId, requester), level, request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

}
