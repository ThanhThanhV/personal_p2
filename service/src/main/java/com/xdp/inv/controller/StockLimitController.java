package com.xdp.inv.controller;

import com.xdp.inv.dto.request.InvRequest;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import com.xdp.inv.dto.request.StockLimitConfigRequest;
import com.xdp.inv.dto.response.StockLimitInfoResponse;
import com.xdp.inv.dto.response.StockLimitResult.Limit;
import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.inv.service.StockLimitService;
import com.xdp.inv.repository.custom.StockLimitCustomRepo.Balance;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "StockLimitController", description = "Quản lý và kiểm soát tồn kho tối thiểu (Min) và tối đa (Max)")
@RegisterReflectionForBinding({StockLimitResult.class, StockLimitResult.Violation.class, StockLimitConfigRequest.class,
        StockLimitInfoResponse.class, StockLimitResult.Snapshot.class, Balance.class})
@RestController
@RequestMapping("/stock-limit")
@RequiredArgsConstructor
public class StockLimitController {
    private final StockLimitService service;

    @PostMapping("/preview")
    @Operation(summary = "Kiểm tra Min/Max trước khi lưu chứng từ, không ghi dữ liệu",
            description = "Tính tổng tồn trên toàn bộ kho của công ty, quy đổi về đơn vị gốc. GI vi phạm khi on_hand - allocated + phần GI đang kiểm đã giữ - tổng xuất < Min; GR vi phạm khi tổng tồn sau nhập > Max; bằng ngưỡng được phép. TRANSFER nội bộ không đổi tổng tồn công ty, kiểm đủ tồn kho nguồn giữ nguyên. BLOCK trả blocked=true, WARN trả cảnh báo cho UI; không ghi lịch sử hoặc giữ tồn.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Thành công - Trả về kết quả kiểm tra Min/Max",
                    content = @Content(schema = @Schema(implementation = StockLimitResult.class))),
            @ApiResponse(responseCode = "400", description = "Dữ liệu không hợp lệ hoặc lỗi nghiệp vụ")
    })
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> preview(
            @Parameter(description = "Id của doanh nghiệp (Tenant)", required = true) @RequestHeader("cid") Long cid,
            @Parameter(description = "Mã tài khoản người dùng thực hiện") @RequestHeader(value = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody InvRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.preview(RequestContext.of(cid, uid), request));
        } catch (Exception error) {
            return ResponseUtils.handlerException(error);
        }
    }

    @PostMapping("/validate-min")
    @Operation(summary = "Kiểm tra ngưỡng tồn kho tối thiểu (Min) trước khi lưu xuất/điều chuyển",
            description = "Payload InvRequest như API lưu, ghép dòng giữ nguyên/sửa/xóa của phiếu. Vi phạm GI khi tổng on_hand trừ allocated của phiếu khác rồi trừ tổng xuất cùng hàng hóa < Min. Phần giữ của chính GI được bù lại, không trừ hai lần. Tồn/giữ luôn đọc mới từ DB; lịch sử chỉ giữ cấu hình và kết quả kiểm. TRANSFER nội bộ không giảm tổng tồn công ty. Hệ thống xác định nhánh theo loại giao dịch; không ghi dữ liệu và không bỏ qua kiểm lại khi lưu.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Thành công - Trả về kết quả kiểm tra Min",
                    content = @Content(schema = @Schema(implementation = StockLimitResult.class))),
            @ApiResponse(responseCode = "400", description = "Dữ liệu không hợp lệ hoặc lỗi nghiệp vụ")
    })
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> minimum(
            @Parameter(description = "Id của doanh nghiệp (Tenant)", required = true) @RequestHeader("cid") Long cid,
            @Parameter(description = "Mã tài khoản người dùng thực hiện") @RequestHeader(value = "uid", defaultValue = "system") String uid,
            @Valid @RequestBody InvRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.preview(RequestContext.of(cid, uid), request));
        } catch (Exception error) {
            return ResponseUtils.handlerException(error);
        }
    }

    @PostMapping("/validate-max")
    @Operation(summary = "Kiểm tra ngưỡng tồn kho tối đa (Max) theo lô giao dịch",
            description = "Cộng tổng lượng nhập cùng hàng hóa qua nhiều kho, quy đổi về đơn vị gốc. Vi phạm khi tổng tồn hiện tại toàn công ty cộng tổng nhập > Max; bằng Max được phép. Trả blocked/violations theo cấu hình WARN/BLOCK, không ghi dữ liệu.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Thành công - Trả về kết quả kiểm tra Max",
                    content = @Content(schema = @Schema(implementation = StockLimitResult.class))),
            @ApiResponse(responseCode = "400", description = "Dữ liệu không hợp lệ hoặc lỗi nghiệp vụ")
    })
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> maximum(
            @Parameter(description = "Id của doanh nghiệp (Tenant)", required = true) @RequestHeader("cid") Long cid,
            @Parameter(description = "Mã tài khoản người dùng thực hiện") @RequestHeader(value = "uid", defaultValue = "system") String uid,
            @RequestBody List<BaseTransactionDTO> lines) {
        try {
            return ResponseUtils.handlerSuccess(service.check(RequestContext.of(cid, uid), lines, Limit.MAX));
        } catch (Exception error) {
            return ResponseUtils.handlerException(error);
        }
    }

    @PostMapping("/context")
    @Operation(summary = "Nạp nhanh cấu hình chế độ kiểm soát và số dư tồn kho theo batch cho PO",
            description = "Lọc theo itemCodes và company từ header cid; trả tổng tồn theo hàng hóa/đơn vị của tất cả kho active. Không lọc siteCodes/warehouseCodes và không xuống cấp vị trí. PO tái sử dụng Item đã nạp để quy đổi, không ghi lịch sử ở endpoint này.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Thành công - Trả về snapshot chế độ và danh sách tồn kho",
                    content = @Content(schema = @Schema(implementation = StockLimitResult.Snapshot.class))),
            @ApiResponse(responseCode = "400", description = "Dữ liệu không hợp lệ hoặc lỗi nghiệp vụ")
    })
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> context(
            @Parameter(description = "Id của doanh nghiệp (Tenant)", required = true) @RequestHeader("cid") Long cid,
            @Parameter(description = "Mã tài khoản người dùng thực hiện") @RequestHeader(value = "uid", defaultValue = "system") String uid,
            @RequestBody ItemWarehouseSearch search) {
        try {
            return ResponseUtils.handlerSuccess(service.snapshot(RequestContext.of(cid, uid), search));
        } catch (Exception error) {
            return ResponseUtils.handlerException(error);
        }
    }
}
