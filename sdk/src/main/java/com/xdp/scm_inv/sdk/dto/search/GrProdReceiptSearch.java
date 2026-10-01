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
@Deprecated(since = "2026-09", forRemoval = true)
public class GrProdReceiptSearch {
    private Instant fromDate;
    private Instant toDate;
}
