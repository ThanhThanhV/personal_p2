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
public class GiProdIssueSearch {
    private Instant fromDate;
    private Instant toDate;
    /** Loc theo 1 NVL (itemId) - null = lay tat ca NVL xuat trong ky. */
    private Long itemId;
}
