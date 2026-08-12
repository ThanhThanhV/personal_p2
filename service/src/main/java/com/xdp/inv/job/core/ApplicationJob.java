package com.xdp.inv.job.core;

import com.xdp.inv.job.dto.request.JobRunRequest;

public interface ApplicationJob {

    String jobCode();

    void execute(JobRunRequest request, boolean manual, Long manualCompanyId, String uid);

    default void execute(JobRunRequest request, boolean manual, Long manualCompanyId, String uid, String executionId) {
        execute(request, manual, manualCompanyId, uid);
    }

    default boolean isGlobalJob() {
        return false;
    }

    default boolean enableLogging() {
        return true;
    }

}
