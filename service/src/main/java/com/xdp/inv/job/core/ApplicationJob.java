package com.xdp.inv.job.core;

import com.xdp.inv.job.dto.request.JobRunRequest;

public interface ApplicationJob {

    String jobCode();

    default void validateRequest(JobRunRequest request, boolean manual) {
        // Most jobs accept an open parameter map. Jobs with a strict contract override this hook.
    }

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
