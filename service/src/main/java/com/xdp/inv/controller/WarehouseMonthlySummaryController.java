package com.xdp.inv.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.xdp.inv.dto.request.WarehouseMonthlySummaryRequest;
import com.xdp.inv.dto.response.WarehouseMonthlySummaryDataResponse;
import com.xdp.inv.dto.response.WarehouseMonthlyAggregateResponse;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.job.job.WarehouseMonthlySummaryJob;
import com.xdp.inv.job.service.core.JobSubmissionService;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.service.summary.WarehouseMonthlySummaryService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/warehouse-monthly-summary")
@RequiredArgsConstructor
public class WarehouseMonthlySummaryController {

    private final WarehouseMonthlySummaryService service;
    private final JobSubmissionService jobSubmissionService;
    private final WarehouseMonthlySummaryRepo summaryRepo;
    private final ObjectMapper objectMapper;

    @PostMapping("/rebuild/submit")
    @Operation(
            summary = "Gửi yêu cầu rebuild chạy nền",
            description = "Trả executionId ngay; giao diện theo dõi tại /jobs/executions/{executionId}."
    )
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> submitRebuild(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestHeader(name = "X-Trigger-Source", defaultValue = "UI") String triggerSource,
            @Valid @RequestBody WarehouseMonthlySummaryRequest request
    ) {
        try {
            if (request.getActionEnum() == com.xdp.scm_inv.sdk.utils.ApplicationConstants.WarehouseMonthlySummaryAction.CALCULATE_BALANCE) {
                throw new IllegalArgumentException("CALCULATE_BALANCE là thao tác đọc; hãy dùng API báo cáo thay vì submit rebuild");
            }
            JobRunRequest jobRequest = new JobRunRequest();
            jobRequest.setParams(objectMapper.convertValue(
                    request, new TypeReference<java.util.Map<String, Object>>() {}));
            return ResponseUtils.handlerSuccess(jobSubmissionService.submit(
                    WarehouseMonthlySummaryJob.JOB_CODE, jobRequest, cid, uid, triggerSource));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/data")
    @Operation(summary = "Tra cứu dữ liệu tổng hợp theo tháng đã rebuild")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> data(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) java.time.LocalDate fromMonth,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) java.time.LocalDate toMonth,
            @RequestParam(required = false) Long siteId,
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) Long locationId,
            @RequestParam(required = false) Long itemId,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(summaryRepo.searchData(
                    cid, fromMonth, toMonth, siteId, warehouseId, locationId, itemId, pageable)
                    .map(WarehouseMonthlySummaryDataResponse::from));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/months")
    @Operation(summary = "Tổng hợp nhập-xuất-tồn theo từng tháng cho biểu đồ/báo cáo")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> months(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) java.time.LocalDate fromMonth,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) java.time.LocalDate toMonth,
            @RequestParam(required = false) Long siteId,
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) String locationType,
            @RequestParam(required = false) Long locationId,
            @RequestParam(required = false) Long itemId
    ) {
        try {
            return ResponseUtils.handlerSuccess(summaryRepo.aggregateByMonth(
                    cid, fromMonth, toMonth, siteId, warehouseId, locationType, locationId, itemId)
                    .stream().map(WarehouseMonthlyAggregateResponse::from).toList());
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping
    @Operation(
            summary = "Tính tồn đầu kỳ, phát sinh và cuối kỳ theo tháng",
            description = "Tính độc lập theo công ty, nhà máy, kho, loại vị trí, vị trí và hàng hóa. "
                    + "Chức năng rebuild sẽ tính giá bình quân tháng và cập nhật lại giá xuất của hàng AVERAGE. "
                    + "Mỗi công ty chỉ được chạy một yêu cầu tại một thời điểm để tránh xung đột số lượng và giá trị."
    )
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> summary(
            @Parameter(description = "ID công ty cần xử lý", example = "8399534749773824") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người thực hiện, dùng để lưu vết cập nhật", example = "system") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Phạm vi tháng/ngày và chức năng cần chạy") @Valid @RequestBody WarehouseMonthlySummaryRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(service.execute(RequestContext.of(cid, uid), request));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

}
