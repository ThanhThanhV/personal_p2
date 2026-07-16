package com.xdp.inv.model;

import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Column;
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

    private Long pricingRunId;

    /**
     * PERIODIC_AVERAGE
     */
    private String pricingMethod;

    /**
     * 2026-06
     */
    private String period;

    @Column(nullable = false)
    private Long itemId;

    /**
     * COMPANY -> 0
     * SITE -> siteId thực
     */
    @Column(nullable = false)
    private Long siteId;

    @Column(nullable = false)
    private Long warehouseId;

    private Long lotId;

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
