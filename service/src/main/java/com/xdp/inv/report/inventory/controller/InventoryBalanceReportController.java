package com.xdp.inv.report.inventory.controller;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportResponse;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import com.xdp.inv.report.inventory.service.InventoryBalanceReportService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/report-v2")
@Tag(
        name = "Báo cáo nhập-xuất-tồn mới",
        description =
                "Báo cáo độc lập đọc warehouse_monthly_summary, không sử dụng inventory-report cũ")
public class InventoryBalanceReportController {

    private final InventoryBalanceReportService service;

    /**
     * Trả báo cáo theo CID trên header. Payload có thể rỗng; khi đó service tự lấy tháng hiện tại,
     * scope WAREHOUSE và các giá trị phân trang/sắp xếp mặc định.
     */
    @PostMapping("/inventory")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Tìm báo cáo nhập-xuất-tồn theo kỳ",
            description =
                    "Mặc định xem tháng hiện tại: lấy closing tháng trước làm tồn đầu và quét phát sinh "
                            + "đã duyệt đến thời điểm gọi API. Không có tồn đầu kỳ thì mặc định bằng 0.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Truy vấn thành công",
                content =
                        @Content(
                                schema =
                                        @Schema(
                                            implementation =
                                                InventoryBalanceReportResponse.class))),
                                            @ApiResponse(
                                            responseCode = "400",
                                            description = "Tham số lọc hoặc phân trang không hợp lệ"),
                                            @ApiResponse(responseCode = "500", description = "Lỗi xử lý báo cáo")
    })
    public ResponseEntity<?> search(
            @Parameter(description = "ID công ty", required = true, example = "8399534749773824")
                    @RequestHeader(name = "cid")
                    Long cid,
            @Parameter(description = "Người thực hiện", example = "system")
                    @RequestHeader(name = "uid", defaultValue = "system")
                    String requester,
            @Parameter(description = "Trang bắt đầu từ 0", example = "0")
                    @RequestParam(name = "page", defaultValue = "0")
                    @Min(0)
                    Integer page,
            @Parameter(description = "Số dòng mỗi trang, tối đa 500", example = "50")
                    @RequestParam(name = "size", defaultValue = "50")
                    @Min(1)
                    @Max(500)
                    Integer size,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = false,
                            description = "Bộ lọc kỳ, hàng hóa, kho và nhóm hàng")
                    @Valid
                    @RequestBody(required = false)
                    InventoryBalanceReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(RequestContext.of(cid, requester), request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/inventory/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Lấy toàn bộ báo cáo nhập-xuất-tồn theo bộ lọc")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Xuất thành công",
                content =
                        @Content(
                                array =
                                        @ArraySchema(
                                                schema =
                                                        @Schema(
                                                            implementation =
                                                                InventoryBalanceReportRow
                                                            .class)))),
                                                            @ApiResponse(responseCode = "400", description = "Tham số lọc không hợp lệ"),
                                                            @ApiResponse(responseCode = "500", description = "Lỗi xử lý báo cáo")
    })
    public ResponseEntity<?> export(
            @Parameter(description = "ID công ty", required = true, example = "8399534749773824")
                    @RequestHeader(name = "cid")
                    Long cid,
            @Parameter(description = "Người thực hiện", example = "system")
                    @RequestHeader(name = "uid", defaultValue = "system")
                    String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = false,
                            description = "Bộ lọc kỳ, hàng hóa, kho và nhóm hàng")
                    @Valid
                    @RequestBody(required = false)
                    InventoryBalanceReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.export(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
