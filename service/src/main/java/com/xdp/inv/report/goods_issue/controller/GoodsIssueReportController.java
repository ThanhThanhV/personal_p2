package com.xdp.inv.report.goods_issue.controller;

import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportRequest;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportResponse;
import com.xdp.inv.report.goods_issue.service.GoodsIssueReportService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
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
@RequestMapping("/report-v2/goods-issues")
@Tag(name = "Bảng kê phiếu xuất")
public class GoodsIssueReportController {
    private final GoodsIssueReportService service;

    @PostMapping
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Tìm bảng kê phiếu xuất",
            description = "Phân trang theo phiếu; mỗi phiếu trả toàn bộ inv_transaction, tài khoản và lô xuất")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Truy vấn thành công",
                    content = @Content(schema = @Schema(implementation = GoodsIssueReportResponse.class))),
            @ApiResponse(responseCode = "400", description = "CID, khoảng ngày, nghiệp vụ hoặc phân trang không hợp lệ"),
            @ApiResponse(responseCode = "500", description = "Lỗi truy vấn hoặc mapping báo cáo")
    })
    public ResponseEntity<?> search(
            @RequestHeader(name = "cid") Long companyId,
            @RequestHeader(name = "uid", defaultValue = "system") String requester,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) Integer page,
            @RequestParam(name = "size", defaultValue = "10") @Min(1) @Max(50) Integer size,
            @Valid @RequestBody(required = false) GoodsIssueReportRequest request) {
        try {
            return ResponseUtils.handlerSuccess(
                    service.search(RequestContext.of(companyId, requester), request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
