package com.xdp.inv.job.service.core;

import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.job.repo.JobExecutionLogRepo;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class JobLogCleanupService {

    JobExecutionLogRepo repo;

    ScmProperties properties;

    @Transactional
    public int cleanupByJobPolicy() {
        int totalDeleted = 0;

        Map<String, ScmProperties.JobConfig> jobs = properties.getMergedJobConfigs();

        if (jobs == null || jobs.isEmpty()) {
            log.info("---> [JobLogCleanup] No job configs found");
            return 0;
        }

        for (Map.Entry<String, ScmProperties.JobConfig> entry : jobs.entrySet()) {
            String jobCode = entry.getKey();
            ScmProperties.JobConfig jobConfig = entry.getValue();

            if (jobConfig == null || jobConfig.getLog() == null) {
                continue;
            }

            int retentionDays = resolveRetentionDays(jobConfig);

            if (retentionDays <= 0) {
                log.info("---> [JobLogCleanup] Skip jobCode={} because retentionDays={}", jobCode, retentionDays);
                continue;
            }

            String timezone = resolveTimezone(jobConfig);

            Instant beforeDate = Instant.from(
                    LocalDate.now(ZoneId.of(timezone))
                            .minusDays(retentionDays)
                            .atStartOfDay(ZoneId.of(timezone))
                            .toInstant()
            );

            int deleted = repo.deleteBeforeByJobCode(jobCode, beforeDate);

            totalDeleted += deleted;

            log.info(
                    "---> [JobLogCleanup] jobCode={}, timezone={}, retentionDays={}, beforeDate={}, deleted={}",
                    jobCode,
                    timezone,
                    retentionDays,
                    beforeDate,
                    deleted
            );
        }

        log.info("---> [JobLogCleanup] Done totalDeleted={}", totalDeleted);

        return totalDeleted;
    }

    private int resolveRetentionDays(ScmProperties.JobConfig jobConfig) {
        if (jobConfig.getLog() == null || jobConfig.getLog().getRetentionDays() == null) {
            return 90;
        }
        return jobConfig.getLog().getRetentionDays();
    }

    private String resolveTimezone(ScmProperties.JobConfig jobConfig) {
        if (jobConfig.getTimezone() == null || jobConfig.getTimezone().isBlank()) {
            return DateUtils.DEFAULT_ZONE;
        }
        return jobConfig.getTimezone();
    }

}