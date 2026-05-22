package com.xdp.inv.job.constant;

public interface JobExecutionStatus {

    int RUNNING = 1;

    int SUCCESS = 2;

    int FAILED = 3;

    int RETRYING = 4;

    int SKIPPED = 5;

}