package com.xdp.inv.job.controller;

import com.xdp.inv.job.repo.JobExecutionLogRepo;
import com.xdp.inv.job.service.core.JobManagerService;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.utils.ResponseUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/jobs")
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequiredArgsConstructor
@Tag(name = "JobController", description = "Job Controller")
public class JobController {

    JobManagerService jobManagerService;

    JobExecutionLogRepo repo;

    @PostMapping("/{jobCode}/run")
    @Operation(summary = "Run Job")
    @ActionMapping(action = ApplicationPermission.VIEW)
    public ResponseEntity<?> runJob(
            @Parameter(description = "Id of Company") @RequestHeader(name = "cid", defaultValue = "0") Long cid,
            @Parameter(description = "Id of User") @RequestHeader(name = "uid", defaultValue = "system") String uid,
            @Parameter(description = "Path Variable JobCode") @PathVariable String jobCode
    ) {
        try {
            jobManagerService.run(jobCode, true, cid, uid);
            return ResponseUtils.handlerSuccess();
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

}