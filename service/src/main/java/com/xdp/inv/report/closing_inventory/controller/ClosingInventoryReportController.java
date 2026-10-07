package com.xdp.inv.report.closing_inventory.controller;

import com.xdp.inv.report.closing_inventory.service.ClosingInventoryReportService;
import com.xdp.inv.report.closing_inventory.dto.ClosingInventoryReportRequest;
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
@Tag(name = "Tồn cuối theo kho V2", description = "Báo cáo tồn cuối theo kho và giá vốn WAC")
public class ClosingInventoryReportController {

    private final ClosingInventoryReportService service;

    @PostMapping("/closing-inventory")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Tồn cuối theo kho, phân bổ theo WAC cuối của nhà máy")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Truy vấn thành công",
                content =
                        @Content(
                                schema =
                                        @Schema(
                                            implementation =
                                                com.xdp.inv.report.closing_inventory.dto
                                            .ClosingInventoryReportResponse
                                            .class))),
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
                    ClosingInventoryReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(RequestContext.of(cid, uid), request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/closing-inventory/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Xuất toàn bộ tồn cuối theo kho sau bộ lọc")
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
                                                                com.xdp.inv.report
                                                            .closing_inventory
                                                            .dto
                                                            .ClosingInventoryReportRow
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
                    ClosingInventoryReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.export(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
