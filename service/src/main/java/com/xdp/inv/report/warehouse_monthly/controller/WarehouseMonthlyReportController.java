package com.xdp.inv.report.warehouse_monthly.controller;

import com.xdp.inv.report.warehouse_monthly.dto.WarehouseMonthlyReportSearch;
import com.xdp.inv.report.warehouse_monthly.service.WarehouseMonthlyReportService;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.policy.utils.Permission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/report-v2")
@Tag(name = "Báo cáo nhập xuất tồn theo tháng V2",
        description = "Báo cáo đọc checkpoint warehouse_monthly_summary và áp dụng scale theo cấu hình công ty")
public class WarehouseMonthlyReportController {

    private final WarehouseMonthlyReportService service;

    @PostMapping("/warehouse-monthly-summary")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Báo cáo nhập-xuất-tồn tổng hợp theo tháng",
            description = "Nhóm linh hoạt theo MONTH, SITE, WAREHOUSE, LOCATION, ITEM; "
                    + "số lượng dùng config.ex, tiền và đơn giá dùng config.scale.")
    public ResponseEntity<?> search(
            @RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String requester,
            @RequestBody WarehouseMonthlyReportSearch request,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.search(
                    RequestContext.of(cid, requester), request, pageable));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }

    @PostMapping("/warehouse-monthly-summary/export")
    @ActionMapping(action = Permission.VIEW)
    @Operation(summary = "Lấy toàn bộ báo cáo tổng hợp tháng theo bộ lọc")
    public ResponseEntity<?> export(@RequestHeader(name = "cid") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody WarehouseMonthlyReportSearch request) {
        try {
            return ResponseUtils.handlerSuccess(service.export(RequestContext.of(cid, uid), request));
        } catch (Exception exception) {
            return ResponseUtils.handlerException(exception);
        }
    }
}
