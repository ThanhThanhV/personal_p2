package com.xdp.inv.job.controller;

import com.xdp.inv.job.dto.request.CreatePartitionRequest;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.job.dto.request.JobExecutionSearchRequest;
import com.xdp.inv.job.dto.response.JobCatalogResponse;
import com.xdp.inv.job.dto.response.JobExecutionDetailResponse;
import com.xdp.inv.job.dto.response.JobExecutionResponse;
import com.xdp.inv.job.dto.response.JobStatusResponse;
import com.xdp.inv.job.repo.JobExecutionLogRepo;
import com.xdp.inv.job.service.business.PartitionMaintenanceService;
import com.xdp.inv.job.service.core.JobManagerService;
import com.xdp.inv.job.service.core.JobSubmissionService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@RestController
@RequestMapping("/jobs")
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequiredArgsConstructor
@Tag(name = "JobController", description = "Job Controller")
public class JobController {

    private static final Instant MIN_EXECUTION_TIME = Instant.EPOCH;
    private static final Instant MAX_EXECUTION_TIME = Instant.parse("9999-12-31T23:59:59Z");

    JobManagerService jobManagerService;
    JobSubmissionService jobSubmissionService;
    PartitionMaintenanceService partitionMaintenanceService;

    JobExecutionLogRepo repo;

    @PostMapping("/{jobCode}/run")
    @Operation(
            summary = "Chạy job đồng bộ (chỉ dùng kiểm thử/quản trị)",
            description = "API giữ HTTP connection đến khi job xong. Giao diện nên dùng POST /jobs/{jobCode}/submit."
    )
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> runJob(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @RequestHeader(name = "X-Trigger-Source", defaultValue = "API") String triggerSource,
            @Parameter(description = "Path Variable JobCode") @PathVariable String jobCode,
            @RequestBody(required = false) JobRunRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(jobSubmissionService.runSynchronously(
                    jobCode, request, cid, uid, triggerSource));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/{jobCode}/submit")
    @Operation(
            summary = "Gửi job chạy nền và nhận executionId ngay",
            description = "API không giữ kết nối đến khi job hoàn tất. Dùng executionId để theo dõi trạng thái, attempt và lỗi chi tiết."
    )
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> submitJob(
            @Parameter(description = "ID công ty") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Người yêu cầu chạy job") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Nguồn gọi: API hoặc UI") @RequestHeader(name = "X-Trigger-Source", defaultValue = "API") String triggerSource,
            @PathVariable String jobCode,
            @RequestBody(required = false) JobRunRequest request
    ) {
        try {
            return ResponseUtils.handlerSuccess(jobSubmissionService.submit(jobCode, request, cid, uid, triggerSource));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/executions/{executionId}/retry")
    @Operation(summary = "Chạy lại execution bằng đúng payload cũ và tạo execution mới")
    @ActionMapping(action = ApplicationPermission.CREATE)
    public ResponseEntity<?> retryExecution(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @PathVariable String executionId
    ) {
        try {
            return ResponseUtils.handlerSuccess(jobSubmissionService.retry(executionId, cid, uid));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/catalog")
    @Operation(summary = "Danh sách job, lịch chạy và trạng thái cấu hình")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> catalog() {
        try {
            List<JobCatalogResponse> result = jobManagerService.availableJobs().stream().map(job -> {
                var config = jobManagerService.jobConfig(job.jobCode());
                return new JobCatalogResponse(
                        job.jobCode(), job.isGlobalJob(), config != null && config.enabledValue(),
                        config == null ? null : config.getCron(), config == null ? null : config.getTimezone());
            }).toList();
            return ResponseUtils.handlerSuccess(result);
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/statuses")
    @Operation(summary = "Danh mục trạng thái job để hiển thị/lọc trên giao diện")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> statuses() {
        return ResponseUtils.handlerSuccess(List.of(
                new JobStatusResponse(0, "QUEUED", "Đã tiếp nhận, đang chờ worker xử lý"),
                new JobStatusResponse(1, "RUNNING", "Đang thực thi"),
                new JobStatusResponse(2, "SUCCESS", "Đã hoàn thành và commit dữ liệu"),
                new JobStatusResponse(3, "FAILED", "Thất bại; xem lỗi và attempt chi tiết"),
                new JobStatusResponse(4, "RETRYING", "Attempt gặp lỗi tạm thời và đang chờ thử lại"),
                new JobStatusResponse(5, "SKIPPED", "Không thực thi, ví dụ node/pod khác đang giữ khóa")
        ));
    }

    @GetMapping("/executions")
    @Operation(summary = "Danh sách các lần submit job để hiển thị trên giao diện")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> executions(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestParam(required = false) String jobCode,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String triggerSource,
            @RequestParam(required = false) String parentExecutionId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant toDate,
            Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(repo.searchExecutions(
                    cid,
                    hasText(jobCode), textOrSentinel(jobCode),
                    status != null, status == null ? -1 : status,
                    hasText(triggerSource), textOrSentinel(triggerSource),
                    hasText(parentExecutionId), textOrSentinel(parentExecutionId),
                    lowerTime(fromDate), upperTime(toDate), pageable).map(JobExecutionResponse::from));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping({"/executions/search", "/search"})
    @Operation(summary = "Tìm kiếm các lần submit job bằng payload")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> searchExecutions(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @RequestBody JobExecutionSearchRequest search,
            Pageable pageable
    ) {
        try {
            if (search == null) {
                throw new IllegalArgumentException("Search payload is required");
            }
            if (search.getFromDate() != null && search.getToDate() != null
                    && search.getFromDate().isAfter(search.getToDate())) {
                throw new IllegalArgumentException("fromDate must not be after toDate");
            }
            List<String> jobCodes = mergeStrings(search.getJobCode(), search.getJobCodes(), false);
            List<Integer> statuses = mergeIntegers(search.getStatus(), search.getStatuses());
            List<String> triggerSources = mergeStrings(
                    search.getTriggerSource(), search.getTriggerSources(), true);
            String parentExecutionId = blankToNull(search.getParentExecutionId());
            String executionId = blankToNull(search.getExecutionId());
            String runBy = blankToNull(search.getRunBy());
            return ResponseUtils.handlerSuccess(repo.searchExecutionsByPayload(
                    cid,
                    !jobCodes.equals(List.of("__none__")), jobCodes,
                    !statuses.equals(List.of(-1)), statuses,
                    !triggerSources.equals(List.of("__none__")), triggerSources,
                    parentExecutionId != null, textOrSentinel(parentExecutionId),
                    executionId != null, textOrSentinel(executionId),
                    runBy != null, textOrSentinel(runBy),
                    lowerTime(search.getFromDate()), upperTime(search.getToDate()), pageable)
                    .map(JobExecutionResponse::from));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/executions/{executionId}/retries")
    @Operation(summary = "Danh sách các execution được chạy lại trực tiếp từ execution này")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> executionRetries(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @PathVariable String executionId
    ) {
        try {
            return ResponseUtils.handlerSuccess(repo
                    .findAllByParentExecutionIdAndAttemptOrderByStartTimeDesc(executionId, 0)
                    .stream()
                    .filter(row -> cid == 0 || cid.equals(row.getCompanyId()))
                    .map(JobExecutionResponse::from)
                    .toList());
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/executions/{executionId}")
    @Operation(summary = "Chi tiết execution, các lần retry và stack trace lỗi")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> executionDetail(
            @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @PathVariable String executionId
    ) {
        try {
            List<JobExecutionResponse> rows = repo.findAllByExecutionIdOrderByAttemptAscStartTimeAsc(executionId)
                    .stream().filter(row -> cid == 0 || cid.equals(row.getCompanyId()))
                    .map(JobExecutionResponse::from).toList();
            JobExecutionResponse master = rows.stream().filter(row -> Integer.valueOf(0).equals(row.attempt()))
                    .findFirst().orElseGet(() -> rows.isEmpty() ? null : rows.get(rows.size() - 1));
            if (master == null) {
                throw new IllegalArgumentException("Execution not found: " + executionId);
            }
            return ResponseUtils.handlerSuccess(new JobExecutionDetailResponse(
                    master, rows.stream().filter(row -> !row.id().equals(master.id())).toList()));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @GetMapping("/get-logs")
    @Operation(summary = "Get Job Logs")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> getLogs(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Param JobCode") @RequestParam(required = false) String jobCode,
            @Parameter(description = "Param Status") @RequestParam(required = false) Integer status,
            @Parameter(description = "Param FromDate") @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant fromDate,
            @Parameter(description = "Param ToDate") @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant toDate,
            @Parameter(description = "Pageable") Pageable pageable
    ) {
        try {
            return ResponseUtils.handlerSuccess(repo.search(
                    cid,
                    hasText(jobCode), textOrSentinel(jobCode),
                    status != null, status == null ? -1 : status,
                    lowerTime(fromDate), upperTime(toDate), pageable));
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    @PostMapping("/partition/create-range")
    @Operation(summary = "Create Partition Range")
    @ActionMapping(action = {ApplicationPermission.CREATE, ApplicationPermission.UPDATE})
    public ResponseEntity<?> createPartitions(
            @RequestBody @Valid CreatePartitionRequest request
    ) {
        try {
            partitionMaintenanceService.createMonthlyPartitions(request.getFromDate(), request.getToDate());
            return ResponseUtils.handlerSuccess();
        } catch (Exception e) {
            return ResponseUtils.handlerException(e);
        }
    }

    private static List<Integer> mergeIntegers(Integer value, List<Integer> values) {
        java.util.stream.Stream<Integer> stream = java.util.stream.Stream.concat(
                value == null ? java.util.stream.Stream.empty() : java.util.stream.Stream.of(value),
                values == null ? java.util.stream.Stream.empty() : values.stream());
        List<Integer> result = stream.filter(Objects::nonNull).distinct().toList();
        return result.isEmpty() ? List.of(-1) : result;
    }

    private static List<String> mergeStrings(String value, List<String> values, boolean uppercase) {
        java.util.stream.Stream<String> stream = java.util.stream.Stream.concat(
                value == null ? java.util.stream.Stream.empty() : java.util.stream.Stream.of(value),
                values == null ? java.util.stream.Stream.empty() : values.stream());
        List<String> result = stream
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(item -> !item.isEmpty())
                .map(item -> uppercase ? item.toUpperCase(Locale.ROOT) : item)
                .distinct()
                .toList();
        return result.isEmpty() ? List.of("__none__") : result;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String textOrSentinel(String value) {
        return hasText(value) ? value.trim() : "__none__";
    }

    private static Instant lowerTime(Instant value) {
        return value == null ? MIN_EXECUTION_TIME : value;
    }

    private static Instant upperTime(Instant value) {
        return value == null ? MAX_EXECUTION_TIME : value;
    }

}
