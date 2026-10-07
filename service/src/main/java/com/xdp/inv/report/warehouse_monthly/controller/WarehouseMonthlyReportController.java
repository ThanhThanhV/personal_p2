package com.xdp.inv.report.warehouse_monthly.controller;

import com.xdp.inv.report.warehouse_monthly.dto.WarehouseMonthlyReportSearch;
import com.xdp.inv.report.warehouse_monthly.dto.WarehouseMonthlyReportRow;
import com.xdp.inv.report.warehouse_monthly.service.WarehouseMonthlyReportService;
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
import org.springdoc.core.annotations.ParameterObject;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/report-v2")
@Tag(
        name = "Báo cáo nhập xuất tồn theo tháng V2",
        description =
                "Báo cáo đọc checkpoint warehouse_monthly_summary và áp dụng scale theo cấu hình công ty")
public class WarehouseMonthlyReportController {

    private final WarehouseMonthlyReportService service;

    @PostMapping("/warehouse-monthly-summary")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Báo cáo nhập-xuất-tồn tổng hợp theo tháng",
            description =
                    "Nhóm linh hoạt theo MONTH, SITE, WAREHOUSE, LOCATION, ITEM; "
                            + "số lượng dùng config.ex, tiền và đơn giá dùng config.scale.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Truy vấn thành công",
                content =
                        @Content(
                                schema =
                                        @Schema(implementation = WarehouseMonthlyReportRow.class))),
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
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = true,
                            description = "Bộ lọc và chiều tổng hợp theo tháng")
                    @RequestBody
                    WarehouseMonthlyReportSearch request,
            @ParameterObject Pageable pageable) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(RequestContext.of(cid, requester), request, pageable));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/warehouse-monthly-summary/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Lấy toàn bộ báo cáo tổng hợp tháng theo bộ lọc")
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
                                                                WarehouseMonthlyReportRow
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
                            required = true,
                            description = "Bộ lọc và chiều tổng hợp theo tháng")
                    @RequestBody
                    WarehouseMonthlyReportSearch request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.export(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
