package com.xdp.inv.report.item_history.controller;

import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportResponse;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.service.ItemHistoryReportServiceV2;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ArraySchema;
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
        name = "Báo cáo lịch sử hàng hóa V2",
        description =
                "API độc lập dùng một custom SQL statement, không phụ thuộc controller/service báo cáo cũ")
public class ItemHistoryReportController {
    private final ItemHistoryReportServiceV2 service;

    @PostMapping("/item-history")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Tìm lịch sử giao dịch hàng hóa",
            description =
                    "Tổng hợp nhập, xuất, điều chỉnh, kiểm kê, điều chuyển, tách và gộp lô. "
                            + "Khử trùng, lọc, sắp xếp, đếm tổng và phân trang trong cùng một SQL statement.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Truy vấn thành công",
                content =
                        @Content(
                                schema =
                                        @Schema(implementation = ItemHistoryReportResponse.class))),
        @ApiResponse(
                responseCode = "400",
                description = "CID, khoảng ngày hoặc tham số phân trang không hợp lệ"),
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
            @Parameter(description = "Cột sắp xếp", example = "TRANSACTION_DATE")
                    @RequestParam(name = "sort", defaultValue = "TRANSACTION_DATE")
                    ItemHistoryReportSort sort,
            @Parameter(
                            description = "Chiều sắp xếp",
                            example = "DESC",
                            schema = @Schema(allowableValues = {"ASC", "DESC"}))
                    @RequestParam(name = "direction", defaultValue = "DESC")
                    String direction,
            @Valid @RequestBody(required = false) ItemHistoryReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(
                            RequestContext.of(cid, requester),
                            request,
                            page,
                            size,
                            sort,
                            direction));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/item-history/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Lấy toàn bộ lịch sử hàng hóa theo bộ lọc")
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
                                                            .item_history.dto
                                                            .ItemHistoryReportRow
                                                            .class)))),
                                                            @ApiResponse(responseCode = "400", description = "Tham số lọc hoặc sắp xếp không hợp lệ"),
                                                            @ApiResponse(responseCode = "500", description = "Lỗi xử lý báo cáo")
    })
    public ResponseEntity<?> export(
            @Parameter(description = "ID công ty", required = true, example = "8399534749773824")
                    @RequestHeader(name = "cid")
                    Long cid,
            @Parameter(description = "Người thực hiện", example = "system")
                    @RequestHeader(name = "uid", defaultValue = "system")
                    String uid,
            @Parameter(description = "Cột sắp xếp", example = "TRANSACTION_DATE")
                    @RequestParam(name = "sort", defaultValue = "TRANSACTION_DATE")
                    ItemHistoryReportSort sort,
            @Parameter(
                            description = "Chiều sắp xếp",
                            example = "DESC",
                            schema = @Schema(allowableValues = {"ASC", "DESC"}))
                    @RequestParam(name = "direction", defaultValue = "DESC")
                    String direction,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = false,
                            description = "Bộ lọc thời gian và hàng hóa")
                    @Valid
                    @RequestBody(required = false)
                    ItemHistoryReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.export(RequestContext.of(cid, uid), request, sort, direction));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
