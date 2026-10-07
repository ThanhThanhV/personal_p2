package com.xdp.inv.report.inventory_status.controller;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory_status.dto.InventoryStatusReportResponse;
import com.xdp.inv.report.inventory_status.dto.InventoryStatusReportRow;
import com.xdp.inv.report.inventory_status.service.InventoryStatusReportService;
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
        name = "Trạng thái tồn theo kho V2",
        description =
                "Projection số lượng theo kho dùng chung engine nhập-xuất-tồn V2 đã kiểm chứng")
public class InventoryStatusReportController {

    private final InventoryStatusReportService service;

    @PostMapping("/inventory-status")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Báo cáo trạng thái tồn theo kho",
            description =
                    "Tồn cuối = tồn đầu + nhập trong kỳ - xuất trong kỳ. Scope luôn là WAREHOUSE.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Truy vấn thành công",
                content =
                        @Content(
                                schema =
                                        @Schema(
                                            implementation =
                                                InventoryStatusReportResponse.class))),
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
                    String uid,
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
                    service.search(RequestContext.of(cid, uid), request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/inventory-status/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Lấy toàn bộ trạng thái tồn theo bộ lọc")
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
                                                                InventoryStatusReportRow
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
