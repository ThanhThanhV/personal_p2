package com.xdp.inv.report.inventory_alert.controller;

import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.service.InventoryAlertReportService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.Parameter;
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
        name = "Cảnh báo số lượng tồn kho V2",
        description =
                "Báo cáo hàng hóa có số lượng tồn cuối ngày thấp hơn mức tối thiểu hoặc vượt mức tối đa")
public class InventoryAlertReportController {

    private final InventoryAlertReportService service;

    @PostMapping("/inventory-alert")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Báo cáo cảnh báo số lượng tồn kho",
            description =
                    "Chỉ trả hàng hóa có số lượng tồn cuối ngày thấp hơn mức tối thiểu hoặc cao hơn mức tối đa. "
                            + "Ngày được hiểu theo múi giờ nghiệp vụ Asia/Ho_Chi_Minh. Báo cáo dùng checkpoint "
                            + "warehouse_monthly_summary gần nhất, chỉ đọc phát sinh sau checkpoint và phân trang tại database.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Kết quả phân trang",
                content =
                        @Content(
                                schema =
                                        @Schema(
                                            implementation =
                                                com.xdp.inv.report.inventory_alert.dto
                                            .InventoryAlertReportResponse
                                            .class))),
                                            @ApiResponse(responseCode = "400", description = "Bộ lọc hoặc ngày chốt tồn không hợp lệ"),
                                            @ApiResponse(responseCode = "403", description = "Không có quyền xem báo cáo")
    })
    public ResponseEntity<?> search(
            @Parameter(
                            description = "ID công ty/tenant",
                            required = true,
                            example = "8399534749773824")
                    @RequestHeader(name = "cid")
                    Long cid,
            @Parameter(description = "ID người dùng gọi API", example = "system")
                    @RequestHeader(name = "uid", defaultValue = "system")
                    String uid,
            @Parameter(
                            description = "Trang bắt đầu từ 0",
                            example = "0",
                            schema = @Schema(minimum = "0"))
                    @RequestParam(name = "page", defaultValue = "0")
                    @Min(0)
                    Integer page,
            @Parameter(
                            description = "Số dòng mỗi trang, tối đa 500",
                            example = "50",
                            schema = @Schema(minimum = "1", maximum = "500"))
                    @RequestParam(name = "size", defaultValue = "50")
                    @Min(1)
                    @Max(500)
                    Integer size,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = true,
                            description =
                                    "Bộ lọc hàng hóa, nhóm hàng, đơn vị tính và ngày chốt tồn")
                    @Valid
                    @RequestBody
                    InventoryAlertReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(RequestContext.of(cid, uid), request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/inventory-alert/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Xuất toàn bộ cảnh báo số lượng tồn kho theo bộ lọc",
            description = "Không phân trang; trả toàn bộ các dòng cảnh báo phù hợp bộ lọc.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Danh sách cảnh báo",
                content =
                        @Content(
                                array =
                                        @ArraySchema(
                                                schema =
                                                        @Schema(
                                                            implementation =
                                                                com.xdp.inv.report
                                                            .inventory_alert.dto
                                                            .InventoryAlertReportRow
                                                            .class)))),
                                                            @ApiResponse(responseCode = "400", description = "Bộ lọc hoặc ngày chốt tồn không hợp lệ"),
                                                            @ApiResponse(responseCode = "403", description = "Không có quyền xem báo cáo")
    })
    public ResponseEntity<?> export(
            @Parameter(
                            description = "ID công ty/tenant",
                            required = true,
                            example = "8399534749773824")
                    @RequestHeader(name = "cid")
                    Long cid,
            @Parameter(description = "ID người dùng gọi API", example = "system")
                    @RequestHeader(name = "uid", defaultValue = "system")
                    String uid,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = true,
                            description =
                                    "Bộ lọc hàng hóa, nhóm hàng, đơn vị tính và ngày chốt tồn")
                    @Valid
                    @RequestBody
                    InventoryAlertReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.export(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
