package com.xdp.inv.report.slow_moving.controller;

import com.xdp.inv.report.slow_moving.dto.SlowMovingItemsRequest;
import com.xdp.inv.report.slow_moving.service.SlowMovingItemsService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/report-v2")
@Tag(name = "Báo cáo hàng hóa, vật tư chậm luân chuyển",
        description = "Báo cáo các mặt hàng còn tồn nhưng chưa xuất hoặc không phát sinh xuất kho trong ngưỡng ngày cấu hình")
public class SlowMovingItemsController {

    private final SlowMovingItemsService service;

    @PostMapping("/slow-moving-items")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Tìm báo cáo hàng hóa, vật tư chậm luân chuyển",
            description = "Lấy tồn từ checkpoint tháng đã chốt gần nhất, áp dụng các giao dịch phát sinh đến toDate "
                    + "và lọc các mặt hàng còn tồn có số ngày từ lần xuất gần nhất đạt ngưỡng days.")
    public ResponseEntity<?> search(
            @Parameter(description = "ID công ty", required = true, example = "8399534749773824")
            @RequestHeader(name = "cid") Long companyId,
            @Parameter(description = "Người thực hiện", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String requester,
            @Parameter(description = "Trang bắt đầu từ 0", example = "0")
            @RequestParam(name = "page", defaultValue = "0") @Min(0) Integer page,
            @Parameter(description = "Số dòng mỗi trang, tối đa 500", example = "50")
            @RequestParam(name = "size", defaultValue = "50") @Min(1) @Max(500) Integer size,
            @Valid @RequestBody(required = false) SlowMovingItemsRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.search(RequestContext.of(companyId, requester), request, page, size));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/slow-moving-items/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Export báo cáo hàng hóa, vật tư chậm luân chuyển",
            description = "Trả toàn bộ dòng dữ liệu theo bộ lọc, không phân trang.")
    public ResponseEntity<?> export(
            @Parameter(description = "ID công ty", required = true, example = "8399534749773824")
            @RequestHeader(name = "cid") Long companyId,
            @Parameter(description = "Người thực hiện", example = "system")
            @RequestHeader(name = "uid", defaultValue = "system") String requester,
            @Valid @RequestBody(required = false) SlowMovingItemsRequest request) {
        try {
            return ResponseUtils.handlerSuccess(service.export(RequestContext.of(companyId, requester), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

}
