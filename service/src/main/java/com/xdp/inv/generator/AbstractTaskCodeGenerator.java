package com.xdp.inv.generator;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public abstract class AbstractTaskCodeGenerator implements TaskCodeGenerator {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final AtomicInteger sequence = new AtomicInteger(1);
    protected Map<String,Object> config;
    @Override
    public String generateCode() {
        LocalDateTime now = LocalDateTime.now();
        String dateStr = now.format(DATE_FORMAT);
        String seqStr = String.format("%04d", sequence.getAndIncrement());
        return String.format("%s-%s-%s", getPrefix(), dateStr, seqStr);
    }

}
