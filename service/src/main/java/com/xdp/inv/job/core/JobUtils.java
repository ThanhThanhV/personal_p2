package com.xdp.inv.job.core;

import org.apache.commons.lang3.exception.ExceptionUtils;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class JobUtils {

    private JobUtils() {
    }

    public static String normalize(String jobCode) {
        return jobCode.toUpperCase().replace("-", "_");
    }

    public static String executionId(String jobCode) {
        return normalize(jobCode)
                + "_"
                + DateTimeFormatter
                .ofPattern("yyyyMMddHHmmssSSS")
                .withZone(ZoneId.systemDefault())
                .format(Instant.now());
    }

    public static String lockKey(String jobCode) {
        return "job:" + jobCode;
    }

    public static String stackTrace(Throwable e) {
        return ExceptionUtils.getStackTrace(e);
    }

    public static Throwable rootCause(Throwable e) {
        Throwable result = e;

        while (result.getCause() != null && result.getCause() != result) {
            result = result.getCause();
        }

        return result;
    }

}