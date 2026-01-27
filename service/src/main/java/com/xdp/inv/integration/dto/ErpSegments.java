package com.xdp.inv.integration.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ErpSegments {
    private String label;
    private String name;
    private Long segmentId;
    private Long segmentValueId;
    private Integer segmentOrder;

    public static ErpSegments of(Long segmentId, Long segmentValueId, Integer order) {
        return ErpSegments.builder()
                .segmentId(segmentId)
                .segmentValueId(segmentValueId)
                .segmentOrder(order)
                .build();
    }
}
