package com.xdp.inv.job.core;

public interface ApplicationJob {

    String jobCode();

    void execute(boolean manual, Long manualCompanyId, String uid);

}