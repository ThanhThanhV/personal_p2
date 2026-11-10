package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvReceiptForInvoiceSearch {
    private Long vendorId;
    private Long customerId;
    private Set<String> codes;
    private Set<String> poHeaderCodes;
    private Set<String> soHeaderCodes;
    private Set<String> doHeaderCodes;
    private String keyword;
    private Instant fromDocumentDate;
    private Instant toDocumentDate;
    @Builder.Default
    private boolean remainingStock = true;
}
