package com.xdp.inv.report.inventory.controller;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.service.InventoryBalanceReportService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
        name = "Báo cáo nhập-xuất-tồn mới",
        description = "Báo cáo độc lập đọc warehouse_monthly_summary, không sử dụng inventory-report cũ"
)
public class InventoryBalanceReportController {

    private final InventoryBalanceReportService service;

    @PostMapping("/inventory-report")
    @ActionMapping(action = Permission.VIEW)
    @Operation(
            summary = "Tìm báo cáo nhập-xuất-tồn theo kỳ",
            description = "Mặc định xem tháng hiện tại: lấy closing tháng trước làm tồn đầu và quét phát sinh "
                    + "đã duyệt đến thời điểm gọi API. Truyền includeRealtime=false để chỉ đọc checkpoint đã chốt."
    )
    public ResponseEntity<?> search(
            @Parameter(description = "ID công ty", required = true, example = "8399534749773824")
            @RequestHeader(name = "cid") Long companyId,
            @Parameter(description = "Trang bắt đầu từ 0", example = "0")
            @RequestParam(name = "page", defaultValue = "0") @jakarta.validation.constraints.Min(0) Integer page,
            @Parameter(description = "Số dòng mỗi trang, tối đa 500", example = "50")
            @RequestParam(name = "size", defaultValue = "50")
            @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(500) Integer size,
            @Valid @RequestBody(required = false) InventoryBalanceReportRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.search(companyId, request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
