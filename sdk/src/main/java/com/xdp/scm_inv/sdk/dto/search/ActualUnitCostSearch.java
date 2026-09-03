package com.xdp.scm_inv.sdk.dto.search;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ActualUnitCostSearch {
    private Instant fromDate;
    private Instant toDate;
    private Long itemId;
}
