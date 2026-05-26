package com.xdp.inv.job.core;

public interface ApplicationJob {

    String jobCode();

    void execute(boolean manual, Long manualCompanyId, String uid);

    default boolean isGlobalJob() {
        return false;
    }

    default boolean enableLogging() {
        return true;
    }

}