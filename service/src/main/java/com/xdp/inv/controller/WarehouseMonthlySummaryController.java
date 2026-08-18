package com.xdp.inv.controller;

import com.xdp.inv.dto.request.WarehouseMonthlySummaryRequest;
import com.xdp.inv.dto.search.WarehouseMonthlySummarySearch;
import com.xdp.inv.report.warehouse_monthly.dto.WarehouseMonthlyReportSearch;
import com.xdp.inv.dto.response.WarehouseMonthlyAggregateResponse;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.job.job.WarehouseMonthlySummaryJob;
import com.xdp.inv.job.service.core.JobSubmissionService;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.service.summary.WarehouseMonthlySummaryService;
import com.xdp.inv.report.warehouse_monthly.service.WarehouseMonthlyReportService;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@RestController
@RequestMapping("/warehouse-monthly-summary")
@RequiredArgsConstructor
public class WarehouseMonthlySummaryController {

    private static final LocalDate MIN_MONTH = LocalDate.of(1900, 1, 1);
    private static final LocalDate MAX_MONTH = LocalDate.of(9999, 12, 1);

    private final WarehouseMonthlySummaryService service;
    private final JobSubmissionService jobSubmissionService;
    private final WarehouseMonthlySummaryRepo summaryRepo;
    private final WarehouseMonthlyReportService reportService;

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
            var action = request.getActionEnum();
            java.util.Map<String, Object> params = new java.util.LinkedHashMap<>();
            params.put("action", request.getAction());
            if (action == com.xdp.scm_inv.sdk.utils.ApplicationConstants.WarehouseMonthlySummaryAction.REBUILD_MONTH) {
                if (request.getYear() == null || request.getMonth() == null
                        || request.getMonth() < 1 || request.getMonth() > 12) {
                    throw new IllegalArgumentException("year/month hợp lệ là bắt buộc với REBUILD_MONTH");
                }
                params.put("year", request.getYear());
                params.put("month", request.getMonth());
            } else if (action == com.xdp.scm_inv.sdk.utils.ApplicationConstants.WarehouseMonthlySummaryAction.REBUILD_RANGE) {
                if (request.getFromDate() == null || request.getToDate() == null) {
                    throw new IllegalArgumentException("fromDate/toDate là bắt buộc với REBUILD_RANGE");
                }
                if (request.getFromDate().isAfter(request.getToDate())) {
                    throw new IllegalArgumentException("fromDate không được sau toDate");
                }
                params.put("fromDate", request.getFromDate());
                params.put("toDate", request.getToDate());
            } else {
                throw new IllegalArgumentException(
                        "Job chỉ hỗ trợ REBUILD_MONTH hoặc REBUILD_RANGE");
            }
            JobRunRequest jobRequest = new JobRunRequest();
            jobRequest.setParams(params);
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
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) java.time.LocalDate fromMonth,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) java.time.LocalDate toMonth,
            @RequestParam(required = false) Long siteId,
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) Long locationId,
            @RequestParam(required = false) Long itemId,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(reportService.enrichData(RequestContext.of(cid, uid), summaryRepo.searchDataWithReferences(
                    cid, lowerMonth(fromMonth), upperMonth(toMonth),
                    siteId != null, idOrSentinel(siteId),
                    warehouseId != null, idOrSentinel(warehouseId),
                    locationId != null, idOrSentinel(locationId),
                    itemId != null, idOrSentinel(itemId), pageable)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping({"/data/search", "/search"})
    @Operation(summary = "Tra cứu dữ liệu tổng hợp theo payload và nhiều điều kiện")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchData(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody WarehouseMonthlySummarySearch search,
            Pageable pageable
    ) {
        try {
            validateSearch(search);
            LocalDate defaultMonth = LocalDate.now().minusMonths(1).withDayOfMonth(1);
            LocalDate fromMonth = search.getFromMonth() == null ? defaultMonth : search.getFromMonth();
            LocalDate toMonth = search.getToMonth() == null ? defaultMonth : search.getToMonth();
            List<Long> siteIds = longValues(search.getSiteIds());
            List<Long> warehouseIds = longValues(search.getWarehouseIds());
            List<String> locationTypes = stringValues(search.getLocationTypes());
            List<Long> locationIds = longValues(search.getLocationIds());
            List<Long> itemIds = longValues(search.getItemIds());
            return ResponseUtils.handlerSuccess(reportService.enrichData(RequestContext.of(cid, uid), summaryRepo.searchDataByPayloadWithReferences(
                    cid, lowerMonth(fromMonth), upperMonth(toMonth),
                    hasValues(search.getSiteIds()), siteIds,
                    hasValues(search.getWarehouseIds()), warehouseIds,
                    hasTextValues(search.getLocationTypes()), locationTypes,
                    hasValues(search.getLocationIds()), locationIds,
                    hasValues(search.getItemIds()), itemIds,
                    pageable)));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping({"/data/export", "/search/export", "/export"})
    @Operation(summary = "Xuất toàn bộ dữ liệu tổng hợp theo payload và nhiều điều kiện")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> exportData(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody WarehouseMonthlySummarySearch search
    ) {
        try {
            validateSearch(search);
            LocalDate defaultMonth = LocalDate.now().minusMonths(1).withDayOfMonth(1);
            LocalDate fromMonth = search.getFromMonth() == null ? defaultMonth : search.getFromMonth();
            LocalDate toMonth = search.getToMonth() == null ? defaultMonth : search.getToMonth();
            List<Long> siteIds = longValues(search.getSiteIds());
            List<Long> warehouseIds = longValues(search.getWarehouseIds());
            List<String> locationTypes = stringValues(search.getLocationTypes());
            List<Long> locationIds = longValues(search.getLocationIds());
            List<Long> itemIds = longValues(search.getItemIds());
            return ResponseUtils.handlerSuccess(reportService.enrichData(
                    RequestContext.of(cid, uid), summaryRepo.searchDataByPayloadWithReferences(
                            cid, lowerMonth(fromMonth), upperMonth(toMonth),
                            hasValues(search.getSiteIds()), siteIds,
                            hasValues(search.getWarehouseIds()), warehouseIds,
                            hasTextValues(search.getLocationTypes()), locationTypes,
                            hasValues(search.getLocationIds()), locationIds,
                            hasValues(search.getItemIds()), itemIds,
                            Pageable.unpaged())).getContent());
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
                    cid, lowerMonth(fromMonth), upperMonth(toMonth),
                    siteId != null, idOrSentinel(siteId),
                    warehouseId != null, idOrSentinel(warehouseId),
                    locationType != null && !locationType.isBlank(),
                    locationType == null ? "__none__" : locationType.trim().toLowerCase(Locale.ROOT),
                    locationId != null, idOrSentinel(locationId),
                    itemId != null, idOrSentinel(itemId))
                    .stream().map(WarehouseMonthlyAggregateResponse::from).toList());
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/months/search")
    @Operation(summary = "Tổng hợp nhập-xuất-tồn theo tháng bằng payload nhiều điều kiện")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchMonths(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestBody WarehouseMonthlySummarySearch search
    ) {
        try {
            validateSearch(search);
            List<Long> siteIds = longValues(search.getSiteIds());
            List<Long> warehouseIds = longValues(search.getWarehouseIds());
            List<String> locationTypes = stringValues(search.getLocationTypes());
            List<Long> locationIds = longValues(search.getLocationIds());
            List<Long> itemIds = longValues(search.getItemIds());
            return ResponseUtils.handlerSuccess(summaryRepo.aggregateByMonthPayload(
                    cid, lowerMonth(search.getFromMonth()), upperMonth(search.getToMonth()),
                    hasValues(search.getSiteIds()), siteIds,
                    hasValues(search.getWarehouseIds()), warehouseIds,
                    hasTextValues(search.getLocationTypes()), locationTypes,
                    hasValues(search.getLocationIds()), locationIds,
                    hasValues(search.getItemIds()), itemIds)
                    .stream().map(WarehouseMonthlyAggregateResponse::from).toList());
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/report/search")
    @Operation(
            summary = "Báo cáo nhập-xuất-tồn tổng hợp theo các chiều tùy chọn",
            description = "Nhóm linh hoạt theo MONTH, SITE, WAREHOUSE, LOCATION, ITEM; trả đồng thời số lượng, "
                    + "giá trị và giá bình quân. Nếu không nhóm theo tháng, đầu kỳ lấy tháng đầu, cuối kỳ lấy tháng cuối."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> report(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestBody WarehouseMonthlyReportSearch search,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(reportService.search(RequestContext.of(cid, uid), search, pageable));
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

    private static void validateSearch(WarehouseMonthlySummarySearch search) {
        if (search == null) {
            throw new IllegalArgumentException("Search payload is required");
        }
        LocalDate fromMonth = firstDay(search.getFromMonth());
        LocalDate toMonth = firstDay(search.getToMonth());
        if (fromMonth != null && toMonth != null && fromMonth.isAfter(toMonth)) {
            throw new IllegalArgumentException("fromMonth must not be after toMonth");
        }
    }

    private static LocalDate firstDay(LocalDate value) {
        return value == null ? null : value.withDayOfMonth(1);
    }

    private static LocalDate lowerMonth(LocalDate value) {
        return value == null ? MIN_MONTH : value.withDayOfMonth(1);
    }

    private static LocalDate upperMonth(LocalDate value) {
        return value == null ? MAX_MONTH : value.withDayOfMonth(1);
    }

    private static Long idOrSentinel(Long value) {
        return value == null ? -1L : value;
    }

    private static boolean hasValues(List<?> values) {
        return values != null && values.stream().anyMatch(Objects::nonNull);
    }

    private static boolean hasTextValues(List<String> values) {
        return values != null && values.stream().filter(Objects::nonNull).anyMatch(value -> !value.isBlank());
    }

    private static List<Long> longValues(List<Long> values) {
        if (!hasValues(values)) return List.of(-1L);
        return values.stream().filter(Objects::nonNull).distinct().toList();
    }

    private static List<String> stringValues(List<String> values) {
        if (values == null) return List.of("__none__");
        List<String> result = values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> value.toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
        return result.isEmpty() ? List.of("__none__") : result;
    }

}
