package com.xdp.inv.job.constant;

public interface JobTriggerSource {
    String API = "API";
    String UI = "UI";
    String SCHEDULER = "SCHEDULER";
    String RETRY = "RETRY";

    static String normalize(String source) {
        if (source == null || source.isBlank()) return API;
        String normalized = source.trim().toUpperCase();
        return switch (normalized) {
            case API, UI, SCHEDULER, RETRY -> normalized;
            default -> API;
        };
    }
}
