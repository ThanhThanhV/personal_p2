package com.xdp.inv.job.constant;

public interface JobExecutionStatus {

    int QUEUED = 0;

    int RUNNING = 1;

    int SUCCESS = 2;

    int FAILED = 3;

    int RETRYING = 4;

    int SKIPPED = 5;

    static String nameOf(Integer status) {
        if (status == null) return "UNKNOWN";
        return switch (status) {
            case QUEUED -> "QUEUED";
            case RUNNING -> "RUNNING";
            case SUCCESS -> "SUCCESS";
            case FAILED -> "FAILED";
            case RETRYING -> "RETRYING";
            case SKIPPED -> "SKIPPED";
            default -> "UNKNOWN";
        };
    }

}
