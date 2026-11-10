package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvReceiptForInvoiceDTO {
    private Long id;
    private String code;
    private String documentNo;
    private Instant documentDate;
    private Instant transDate;
    private String transType;
    private String currency;
    private BigDecimal totalAmount;
    private String description;
    private Long vendorId;
    private Long customerId;
    @Builder.Default
    private List<InvReceiptTransactionDTO> transactions = new ArrayList<>();
}
