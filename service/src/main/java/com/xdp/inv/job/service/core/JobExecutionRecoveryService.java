package com.xdp.inv.job.service.core;

import com.xdp.inv.job.constant.JobExecutionStatus;
import com.xdp.inv.job.core.JobUtils;
import com.xdp.inv.job.repo.JobExecutionLogRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class JobExecutionRecoveryService {

    private final JobExecutionLogRepo repo;
    private final JobExecutionLogService logService;
    private final JobLockService lockService;

    @Value("${scm.job.execution-stale-minutes:10}")
    private long staleMinutes;

    /**
     * Pod chết sẽ làm Redisson watchdog nhả khóa, nhưng không còn thread để cập nhật master log.
     * Chỉ kết luận FAILED khi execution đã cũ và khóa job thực sự không còn được giữ.
     */
    @Scheduled(
            fixedDelayString = "${scm.job.execution-recovery-delay-ms:300000}",
            initialDelayString = "${scm.job.execution-recovery-initial-delay-ms:300000}"
    )
    public void recoverAbandonedExecutions() {
        Instant beforeTime = Instant.now().minus(Duration.ofMinutes(Math.max(staleMinutes, 1)));
        List<Integer> activeStatuses = List.of(JobExecutionStatus.QUEUED, JobExecutionStatus.RUNNING);

        repo.findStaleMasterExecutions(activeStatuses, beforeTime, PageRequest.of(0, 200))
                .forEach(execution -> {
                    String lockKey = JobUtils.lockKey(execution.getJobCode());
                    if (lockService.isLocked(lockKey)) {
                        return;
                    }
                    String message = "Execution bị gián đoạn vì worker/pod không còn hoạt động";
                    String detail = "Không còn distributed lock sau " + Math.max(staleMinutes, 1)
                            + " phút; có thể submit lại bằng params đã lưu trong execution";
                    try {
                        logService.failedExecution(execution.getExecutionId(), message, detail);
                        log.warn("Recovered abandoned executionId={}, jobCode={} as FAILED",
                                execution.getExecutionId(), execution.getJobCode());
                    } catch (Exception exception) {
                        log.error("Cannot recover abandoned executionId={}", execution.getExecutionId(), exception);
                    }
                });
    }
}
