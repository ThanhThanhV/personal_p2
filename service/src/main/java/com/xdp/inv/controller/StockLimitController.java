package com.xdp.inv.controller;

import com.xdp.inv.dto.request.InvRequest;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import com.xdp.inv.dto.request.StockLimitConfigRequest;
import com.xdp.inv.dto.response.StockLimitInfoResponse;
import com.xdp.inv.dto.response.StockLimitResult.Limit;
import com.xdp.inv.dto.response.StockLimitResult;
import com.xdp.inv.service.StockLimitService;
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
        StockLimitInfoResponse.class, StockLimitResult.Snapshot.class})
@RestController
@RequestMapping("/stock-limit")
@RequiredArgsConstructor
public class StockLimitController {
    private final StockLimitService service;

    @PostMapping("/preview")
    @Operation(summary = "Kiểm tra Min/Max trước khi lưu chứng từ, không ghi dữ liệu",
            description = "Nhận payload InvRequest tương tự API lưu; tự động kiểm tra Min đối với GI/TRANSFER và Max đối với GR. Trả về trạng thái blocked=true nếu vi phạm ở chế độ BLOCK, hoặc danh sách vi phạm để UI xác nhận lưu tiếp ở chế độ WARN.")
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
            description = "Nhận payload InvRequest; kiểm tra ngưỡng Min cho xuất kho (GI) và điều chuyển kho nguồn (TRANSFER). Trả về vi phạm mà không ghi dữ liệu vào database.")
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
            description = "Nhận danh sách dòng giao dịch nhập kho/mua hàng (BaseTransactionDTO); kiểm tra ngưỡng Max phục vụ tích hợp tự động với phân hệ Đơn mua hàng (PO).")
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
            description = "Nạp chế độ kiểm soát (WARN/BLOCK) và số dư tồn kho on-hand theo điều kiện lọc ItemWarehouseSearch phục vụ phân hệ PO tính toán mà không cần gọi Master Data.")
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
