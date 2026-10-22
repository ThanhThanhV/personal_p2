package com.xdp.inv.report.support.purchase_transaction.controller;

import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseMovementApiResponse;
import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseMovementRequest;
import com.xdp.inv.report.support.purchase_transaction.service.PurchaseMovementService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API support liên service: trả nguồn Kho thô để PO lập báo cáo giao dịch mua hàng.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/report-support/purchase-transaction-movements")
@Tag(name = "Support PO — dữ liệu movement mua hàng", description = "API hỗ trợ liên service, tách riêng khỏi các báo cáo người dùng của Kho")
public class PurchaseMovementController {

    private final PurchaseMovementService service;

    @PostMapping
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Lấy batch dữ liệu thô để PO lập báo cáo giao dịch mua hàng",
            description = "Chỉ đọc schema Kho bằng một SQL; không tính tiền/đơn giá/dấu báo cáo hoặc group supplier. "
                    + "Trả toàn bộ lô của transaction có ít nhất một nguồn mua để PO phân bổ đúng trước khi lọc. "
                    + "Truy nguồn GR qua nhiều bước điều chuyển/tách/gộp với thời điểm phát sinh; TRN chuẩn hóa TRANSFER. "
                    + "Trả SOURCE/TARGET, kho đối ứng và glDocumentCode từ metadata callback, không chứa bút toán GL. "
                    + "transactionAmount lặp theo lô là tổng dòng gốc mỗi vế; PO không được SUM trực tiếp. "
                    + "sourceCount=0: không thuộc mua; 1: nguồn duy nhất; >1: lô trộn nguồn. reversal=true là DOCUMENT-CANCEL. "
                    + "SUPPORT_PO_001: bộ lọc sai; SUPPORT_PO_002: vượt 50.000 dòng, cần thu hẹp kỳ. Không trả dataset bị cắt.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Envelope data là danh sách nguồn thô, rỗng nếu không có phát sinh",
                    content = @Content(schema = @Schema(implementation = PurchaseMovementApiResponse.Batch.class))),
            @ApiResponse(responseCode = "400", description = "CID/khoảng ngày/loại giao dịch sai hoặc vượt giới hạn nguồn",
                    content = @Content(schema = @Schema(implementation = PurchaseMovementApiResponse.Error.class))),
            @ApiResponse(responseCode = "403", description = "Không có quyền xem"),
            @ApiResponse(responseCode = "500", description = "Lỗi truy vấn nguồn", content = @Content(schema = @Schema(implementation = PurchaseMovementApiResponse.Error.class)))
    })
    public ResponseEntity<?> find(
            @Parameter(description = "ID công ty/tenant", required = true, example = "665005190681088")
            @RequestHeader("cid")
            Long cid,

            @Parameter(description = "Người gọi", example = "system")
            @RequestHeader(value = "uid", defaultValue = "system")
            String uid,

            @Parameter(description = "Ngôn ngữ thông báo", schema = @Schema(allowableValues = {"en", "vi", "lo"}))
            @RequestHeader(value = "Accept-Language", defaultValue = "vi")
            String locale,

            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, description = "Cùng bộ lọc nguồn dùng cho báo cáo PO, không có bộ lọc PO/supplier",
                    content = @Content(schema = @Schema(implementation = PurchaseMovementRequest.class), examples = @ExampleObject(value = """
                            {"fromDate":"2026-10-01T00:00:00+07:00","toDate":"2026-10-31T23:59:59.999999+07:00",
                             "transactions":["GR","ADJ-IN","ADJ-OUT","TRANSFER"],"itemCodes":[],"itemKeyword":""}
                            """)))
            @Valid
            @RequestBody
            PurchaseMovementRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.find(RequestContext.of(cid, uid, locale), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
