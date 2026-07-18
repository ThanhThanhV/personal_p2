package com.xdp.inv.report.controller;

import com.xdp.inv.report.dto.request.InventoryReportRequest;
import com.xdp.inv.report.dto.request.ItemHistoryReportRequest;
import com.xdp.inv.report.dto.response.InventoryReportResponse;
import com.xdp.inv.report.dto.response.ItemHistoryReportResponse;
import com.xdp.inv.report.service.InventoryReportDetailService;
import com.xdp.inv.report.service.InventoryReportService;
import com.xdp.inv.report.service.ItemHistoryReportService;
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
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Pageable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("report-v2")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Tag(name = "ReportController", description = "Các API báo cáo")
public class ReportController {

    final InventoryReportService inventoryReportService;

    final InventoryReportDetailService inventoryReportDetailService;

    final ItemHistoryReportService itemHistoryReportService;

    @PostMapping("/inventory-report")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Báo cáo nhập xuất tồn có phân trang",
            description = "Tổng hợp tồn đầu, nhập, xuất và tồn cuối theo hàng hóa, nhà máy và kho. "
                    + "Dữ liệu và tổng số bản ghi được xử lý trong một lần gọi DB.",
            responses = {
                    @ApiResponse(
                            responseCode = "200",
                            description = "Lập báo cáo thành công",
                            content = @Content(schema = @Schema(implementation = InventoryReportResponse.class))
                    ),
                    @ApiResponse(responseCode = "400", description = "Ngày báo cáo hoặc điều kiện phân trang không hợp lệ"),
                    @ApiResponse(responseCode = "500", description = "Lỗi xử lý báo cáo")
            }
    )
    public ResponseEntity<?> report(
            @Parameter(description = "ID công ty", required = true, example = "1")
            @RequestHeader(name = "cid") Long companyId,

            @Parameter(description = "Người thực hiện", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String requester,

            @Valid @RequestBody InventoryReportRequest request,

            @ParameterObject Pageable pageable
    ) {
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            return ResponseUtils.handlerSuccess(inventoryReportService.report(context, request, pageable));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/inventory-report-detail")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Báo cáo nhập xuất tồn chi tiết có phân trang",
            description = "Tách riêng nhập, xuất, điều chỉnh tăng/giảm, điều chuyển từ/đến, "
                    + "tách lô và gộp lô theo hàng hóa, nhà máy và kho.",
            responses = {
                    @ApiResponse(
                            responseCode = "200",
                            description = "Lập báo cáo chi tiết thành công",
                            content = @Content(schema = @Schema(implementation = InventoryReportResponse.class))
                    ),
                    @ApiResponse(responseCode = "400", description = "Ngày báo cáo hoặc điều kiện phân trang không hợp lệ"),
                    @ApiResponse(responseCode = "500", description = "Lỗi xử lý báo cáo")
            }
    )
    public ResponseEntity<?> reportDetail(
            @Parameter(description = "ID công ty", required = true, example = "1")
            @RequestHeader(name = "cid") Long companyId,

            @Parameter(description = "Người thực hiện", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String requester,

            @Valid @RequestBody InventoryReportRequest request,

            @ParameterObject Pageable pageable
    ) {
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            return ResponseUtils.handlerSuccess(inventoryReportDetailService.report(context, request, pageable));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/item-history-report")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Báo cáo lịch sử hàng hóa có phân trang",
            description = "Tra cứu lịch sử nhập, xuất, điều chỉnh, điều chuyển, tách và gộp lô. "
                    + "Dữ liệu được lọc, khử trùng, tổng hợp và phân trang trong một lần gọi DB.",
            responses = {
                    @ApiResponse(
                            responseCode = "200",
                            description = "Lập báo cáo lịch sử hàng hóa thành công",
                            content = @Content(schema = @Schema(implementation = ItemHistoryReportResponse.class))
                    ),
                    @ApiResponse(responseCode = "400", description = "Khoảng ngày hoặc điều kiện phân trang không hợp lệ"),
                    @ApiResponse(responseCode = "500", description = "Lỗi xử lý báo cáo")
            }
    )
    public ResponseEntity<?> itemHistoryReport(
            @Parameter(description = "ID công ty", required = true, example = "1")
            @RequestHeader(name = "cid") Long companyId,

            @Parameter(description = "Người thực hiện", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String requester,

            @Valid @RequestBody ItemHistoryReportRequest request,

            @ParameterObject Pageable pageable
    ) {
        try {
            RequestContext context = RequestContext.of(companyId, requester);
            return ResponseUtils.handlerSuccess(itemHistoryReportService.report(context, request, pageable));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
