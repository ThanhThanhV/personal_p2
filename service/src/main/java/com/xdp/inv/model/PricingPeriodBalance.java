package com.xdp.inv.model;

import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
})
public class PricingPeriodBalance extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    private Long id;

    private Long pricingConfigId;

    /**
     * PERIODIC_AVERAGE
     */
    private String pricingMethod;

    /**
     * 2026-06
     */
    private String period;

    @Deprecated
    private Long itemId;
    private String itemCode;

    /**
     * COMPANY -> 0
     * SITE -> siteId thực
     */
    @Deprecated
    private Long siteId;
    private String siteCode;

    @Deprecated
    private Long warehouseId;
    private String warehouseCode;

    @Deprecated
    private Long lotId;
    private String lotCode;

    private String unit;

    private BigDecimal openingQty;

    private BigDecimal openingAmount;

    private BigDecimal receiptQty;

    private BigDecimal receiptAmount;

    private BigDecimal issueQty;

    private BigDecimal issueAmount;

    private BigDecimal averageCost;

    private BigDecimal closingQty;

    private BigDecimal closingAmount;

    private BigDecimal transferInQty;
    private BigDecimal transferInAmount;

    private BigDecimal transferOutQty;
    private BigDecimal transferOutAmount;
}