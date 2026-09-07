package com.xdp.inv.mobile.dto.response;

import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotTransactionMobileResponse {

    private String lotCode;

    private BigDecimal availableQuantity;

    private BigDecimal transferQuantity;

    private BigDecimal unitPrice;

    private String unit;

    private String sourceWarehouse;

    private String destinationWarehouse;

    //private String sourceSite;

    //private String destinationSite;

    private String sourceLocation;

    private String destinationLocation;

    private String refCode;

}
