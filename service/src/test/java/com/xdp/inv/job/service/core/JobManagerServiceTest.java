package com.xdp.inv.job.service.core;

import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.job.core.ApplicationJob;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JobManagerServiceTest {

    @Test
    void manualAndScheduledExecutionUseTheSameClusterLockKey() {
        ApplicationJob job = mock(ApplicationJob.class);
        when(job.jobCode()).thenReturn("partition-create");
        ScmProperties properties = mock(ScmProperties.class);
        ScmProperties.JobConfig config = mock(ScmProperties.JobConfig.class);
        ScmProperties.LockConfig lockConfig = mock(ScmProperties.LockConfig.class);
        when(properties.getJob("partition-create")).thenReturn(config);
        when(config.enabledValue()).thenReturn(true);
        when(config.getLock()).thenReturn(lockConfig);
        when(config.isUseCompany(100L)).thenReturn(true);
        when(lockConfig.getWaitTimeSeconds()).thenReturn(0L);
        when(lockConfig.getRetryAttempts()).thenReturn(1);
        when(lockConfig.getRetryDelayMs()).thenReturn(0L);
        JobLockService lockService = mock(JobLockService.class);
        JobManagerService manager = new JobManagerService(List.of(job), properties, lockService);

        manager.run("partition-create", null, false, null, "system_job");
        manager.run("partition-create", null, true, 100L, "tester");

        verify(lockService, times(2)).runWithLock(
                eq("job:partition-create"), eq(0L), eq(1), eq(0L), any(Runnable.class));
    }
}
