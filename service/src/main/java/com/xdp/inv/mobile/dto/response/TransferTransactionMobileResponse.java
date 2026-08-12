package com.xdp.inv.mobile.dto.response;

import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TransferTransactionMobileResponse {

    private String lotCode;

    private Integer status;

    private String documentCode;

    private Instant documentDate;

    private Instant transactionDate;

    private String createBy;

    private BigDecimal totalAmount;

}
