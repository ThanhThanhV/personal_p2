package com.xdp.inv.mobile.dto.response;

import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotTransactionMobileDTO {

    private String lotCode;

    private Integer status;

    private String documentCode;

    private Instant documentDate;

    private Instant transactionDate;

    private String createdBy;

    private BigDecimal totalAmount;

    private BigDecimal availableQuantity;

    private BigDecimal transferQuantity;

    private BigDecimal unitPrice;

    private String unit;

    private String warehouseCode;

    private String siteCode;

    private String locationCode;

    private Long warehouseId;

    private Long siteId;

    private Long locationId;

    private String refType;

    private String refCode;


    public LotTransactionMobileDTO(
            String lotCode,
            BigDecimal availableQuantity,
            BigDecimal transferQuantity,
            BigDecimal unitPrice,
            String unit,
            String warehouseCode,
            String siteCode,
            String locationCode,
            Long warehouseId,
            Long siteId,
            Long locationId,
            String refType,
            String refCode
    ) {
        this.lotCode = lotCode;
        this.availableQuantity = availableQuantity;
        this.transferQuantity = transferQuantity;
        this.unitPrice = unitPrice;
        this.unit = unit;
        this.warehouseCode = warehouseCode;
        this.siteCode = siteCode;
        this.locationCode = locationCode;
        this.warehouseId = warehouseId;
        this.siteId = siteId;
        this.locationId = locationId;
        this.refType = refType;
        this.refCode = refCode;
    }


    public static LotTransactionMobileDTO of(
            LotTransactionDTO dto
    ) {
        return LotTransactionMobileDTO.builder()
                .lotCode(dto.getLotCode())
                .transferQuantity(dto.getQuantity())
                .unitPrice(dto.getUnitCost())
                .unit(dto.getUnit())
                //.sourceWarehouse(dto.getWarehouseCode())
                //.destinationWarehouse(dto.getToWarehouseCode())
                //.location(dto.getLocationCode())
                //.description(dto.getReason())
                .build();
    }
}