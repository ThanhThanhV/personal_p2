package com.xdp.inv.job.controller;

import com.xdp.inv.job.dto.request.CreatePartitionRequest;
import com.xdp.inv.job.dto.request.JobRunRequest;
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

@RestController
@RequestMapping("/jobs")
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequiredArgsConstructor
@Tag(name = "JobController", description = "Job Controller")
public class JobController {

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
                    cid, jobCode, status, triggerSource, parentExecutionId,
                    fromDate, toDate, pageable).map(JobExecutionResponse::from));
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
            return ResponseUtils.handlerSuccess(repo.search(cid, jobCode, status, fromDate, toDate, pageable));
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

}
