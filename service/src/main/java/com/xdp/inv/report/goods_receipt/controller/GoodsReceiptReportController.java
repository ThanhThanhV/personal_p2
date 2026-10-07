package com.xdp.inv.report.goods_receipt.controller;

import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportRequest;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportResponse;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportHeader;
import com.xdp.inv.report.goods_receipt.service.GoodsReceiptReportService;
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
        name = "Bảng kê phiếu nhập",
        description =
                "Báo cáo GR, điều chỉnh tăng và dòng nhận điều chuyển; phân trang theo phiếu và trả đủ details")
public class GoodsReceiptReportController {

    private final GoodsReceiptReportService service;

    @PostMapping("/goods-receipts")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Tìm bảng kê phiếu nhập",
            description =
                    "Một lần gọi database trả các phiếu trong trang cùng toàn bộ giao dịch, lô, kho và "
                            + "tài khoản của từng phiếu. Page/size áp dụng cho header, không áp dụng cho details.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Truy vấn thành công",
                content =
                        @Content(
                                schema =
                                        @Schema(
                                            implementation =
                                                GoodsReceiptReportResponse.class))),
                                            @ApiResponse(
                                            responseCode = "400",
                                            description = "CID, khoảng ngày, phân trang hoặc nghiệp vụ không hợp lệ"),
                                            @ApiResponse(responseCode = "500", description = "Lỗi truy vấn hoặc xử lý báo cáo")
    })
    public ResponseEntity<?> search(
            @Parameter(description = "ID công ty", required = true, example = "8399534749773824")
                    @RequestHeader(name = "cid")
                    Long cid,
            @Parameter(description = "Người thực hiện", example = "system")
                    @RequestHeader(name = "uid", defaultValue = "system")
                    String uid,
            @Parameter(description = "Trang header, bắt đầu từ 0", example = "0")
                    @RequestParam(name = "page", defaultValue = "0")
                    @Min(0)
                    Integer page,
            @Parameter(
                            description =
                                    "Số phiếu mỗi trang, tối đa 50; mỗi phiếu có thể chứa hàng nghìn details",
                            example = "10")
                    @RequestParam(name = "size", defaultValue = "10")
                    @Min(1)
                    @Max(50)
                    Integer size,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                            required = false,
                            description =
                                    "Bộ lọc chứng từ, vật tư, kho, lô và tài khoản; để trống lấy GR/ADJ-IN/TRANSFER")
                    @Valid
                    @RequestBody(required = false)
                    GoodsReceiptReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(RequestContext.of(cid, uid), request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/goods-receipts/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Export bảng kê phiếu nhập",
            description = "Trả toàn bộ phiếu và chi tiết theo bộ lọc, không phân trang.")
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
                                                                GoodsReceiptReportHeader
                                                            .class)))),
                                                            @ApiResponse(
                                                            responseCode = "400",
                                                            description = "CID, khoảng ngày hoặc nghiệp vụ không hợp lệ"),
                                                            @ApiResponse(responseCode = "500", description = "Lỗi truy vấn hoặc xử lý báo cáo")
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
                            description =
                                    "Bộ lọc giống API tìm kiếm; để trống lấy GR/ADJ-IN/TRANSFER")
                    @Valid
                    @RequestBody(required = false)
                    GoodsReceiptReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.export(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
