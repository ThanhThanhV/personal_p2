package com.xdp.inv.job.config;

import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.job.core.ApplicationJob;
import com.xdp.inv.job.service.core.JobManagerService;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.Trigger;
import org.springframework.scheduling.TriggerContext;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

@Slf4j
@Configuration
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class JobSchedulerRegistrar implements SchedulingConfigurer {

    List<ApplicationJob> jobs;

    ScmProperties properties;

    JobManagerService jobManagerService;

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(10);
        scheduler.setThreadNamePrefix("job-zimji-scheduler-");
        scheduler.initialize();

        registrar.setTaskScheduler(scheduler);

        for (ApplicationJob job : jobs) {
            registerJob(registrar, job);
        }
    }

    private void registerJob(
            ScheduledTaskRegistrar registrar,
            ApplicationJob job
    ) {
        String jobCode = job.jobCode();

        ScmProperties.JobConfig config = properties.getJob(jobCode);

        if (ObjectUtils.isEmpty(config)) {
            log.warn("---> [JobScheduler] Config not found, jobCode={}", jobCode);
            return;
        }

        if (!config.getEnabled()) {
            log.info("---> [JobScheduler] Disabled, jobCode={}", jobCode);
            return;
        }

        if (ObjectUtils.isEmpty(config.getCron())) {
            log.warn("---> [JobScheduler] Empty cron, jobCode={}", jobCode);
            return;
        }

        registrar.addTriggerTask(
                () -> runJob(jobCode),
                triggerContext -> nextExecution(config, triggerContext)
        );

        log.info("---> [JobScheduler] Registered jobCode={}, cron={}, timezone={}",
                jobCode,
                config.getCron(),
                config.getTimezone());
    }

    private void runJob(String jobCode) {
        try {
            jobManagerService.run(
                    jobCode,
                    null,
                    false,
                    null,
                    "system_job"
            );
        } catch (Exception e) {
            log.error("---> [JobScheduler] Error running jobCode={}", jobCode, e);
        }
    }

    private Instant nextExecution(ScmProperties.JobConfig config, TriggerContext triggerContext) {
        String timezone = config.getTimezone() == null || config.getTimezone().isBlank()
                ? DateUtils.DEFAULT_ZONE
                : config.getTimezone();

        Trigger trigger = new CronTrigger(config.getCron(), ZoneId.of(timezone));
        return trigger.nextExecution(triggerContext);
    }

}