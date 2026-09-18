/**
package com.xdp.inv.observer.event;

import lombok.*;

import java.util.Map;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MetricSummaryEvent extends AbstractEvent {

    private Long companyId;
    private Map<String, Object> payload;
    private String event;

    public MetricSummaryEvent(Long companyId, String event, Map<String, Object> payload) {
        this.event=event;
        this.payload = payload;
        this.companyId=companyId;
    }

    @Override
    public void clear() {
        this.companyId = null;
        this.payload = null;
        this.event = null;
    }

    @Override
    public boolean isValid() {
        return companyId != null && payload != null && event!=null;
    }

    @Override
    public String getEvent() {
        return "calculator";
    }


} */
