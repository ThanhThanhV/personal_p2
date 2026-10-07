package com.xdp.inv.report.goods_issue.controller;

import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportRequest;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportResponse;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportHeader;
import com.xdp.inv.report.goods_issue.service.GoodsIssueReportService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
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
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/report-v2")
@Tag(
        name = "Bảng kê phiếu xuất",
        description =
                "Báo cáo GI và điều chỉnh giảm; phân trang theo phiếu và trả đủ giao dịch, lô, hạch toán")
public class GoodsIssueReportController {
    private final GoodsIssueReportService service;

    @PostMapping("/goods-issues")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Tìm bảng kê phiếu xuất",
            description =
                    "Phân trang theo phiếu; mỗi phiếu trả toàn bộ inv_transaction, tài khoản và lô xuất")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Truy vấn thành công",
                content =
                        @Content(
                                schema = @Schema(implementation = GoodsIssueReportResponse.class))),
        @ApiResponse(
                responseCode = "400",
                description = "CID, khoảng ngày, nghiệp vụ hoặc phân trang không hợp lệ"),
        @ApiResponse(responseCode = "500", description = "Lỗi truy vấn hoặc mapping báo cáo")
    })
    public ResponseEntity<?> search(
            @Parameter(description = "ID công ty", required = true, example = "8399534749773824")
                    @RequestHeader(name = "cid")
                    Long companyId,
            @Parameter(description = "Người thực hiện", example = "system")
                    @RequestHeader(name = "uid", defaultValue = "system")
                    String requester,
            @Parameter(description = "Trang phiếu, bắt đầu từ 0", example = "0")
                    @RequestParam(name = "page", defaultValue = "0")
                    @Min(0)
                    Integer page,
            @Parameter(
                            description =
                                    "Số phiếu mỗi trang, tối đa 50; mỗi phiếu trả toàn bộ giao dịch",
                            example = "10")
                    @RequestParam(name = "size", defaultValue = "10")
                    @Min(1)
                    @Max(50)
                    Integer size,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = false,
                            description =
                                    "Bộ lọc chứng từ, vật tư, kho, lô và tài khoản; để trống lấy GI/ADJ-OUT/TRANSFER và loại GI-RET")
                    @Valid
                    @RequestBody(required = false)
                    GoodsIssueReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(RequestContext.of(companyId, requester), request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/goods-issues/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Export bảng kê phiếu xuất",
            description =
                    "Trả toàn bộ phiếu, giao dịch, lô và hạch toán theo bộ lọc, không phân trang.")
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
                                                                GoodsIssueReportHeader
                                                            .class)))),
                                                            @ApiResponse(
                                                            responseCode = "400",
                                                            description = "CID, khoảng ngày hoặc nghiệp vụ không hợp lệ"),
                                                            @ApiResponse(responseCode = "500", description = "Lỗi truy vấn hoặc mapping báo cáo")
    })
    public ResponseEntity<?> export(
            @Parameter(description = "ID công ty", required = true, example = "8399534749773824")
                    @RequestHeader(name = "cid")
                    Long companyId,
            @Parameter(description = "Người thực hiện", example = "system")
                    @RequestHeader(name = "uid", defaultValue = "system")
                    String requester,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = false,
                            description =
                                    "Bộ lọc giống API tìm kiếm; để trống lấy GI/ADJ-OUT/TRANSFER và loại GI-RET")
                    @Valid
                    @RequestBody(required = false)
                    GoodsIssueReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.export(RequestContext.of(companyId, requester), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
