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
     * AVERAGE_PERIOD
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

    @Column(precision = 38, scale = 6)
    private BigDecimal openingQty;

    @Column(precision = 38, scale = 6)
    private BigDecimal openingAmount;

    @Column(precision = 38, scale = 6)
    private BigDecimal receiptQty;

    @Column(precision = 38, scale = 6)
    private BigDecimal receiptAmount;

    @Column(precision = 38, scale = 6)
    private BigDecimal issueQty;

    @Column(precision = 38, scale = 6)
    private BigDecimal issueAmount;

    @Column(precision = 38, scale = 6)
    private BigDecimal averageCost;

    @Column(precision = 38, scale = 6)
    private BigDecimal closingQty;

    @Column(precision = 38, scale = 6)
    private BigDecimal closingAmount;

    @Column(precision = 38, scale = 6)
    private BigDecimal transferInQty;
    @Column(precision = 38, scale = 6)
    private BigDecimal transferInAmount;

    @Column(precision = 38, scale = 6)
    private BigDecimal transferOutQty;
    @Column(precision = 38, scale = 6)
    private BigDecimal transferOutAmount;

    @Column(precision = 38, scale = 6)
    private BigDecimal adjustInQty;
    @Column(precision = 38, scale = 6)
    private BigDecimal adjustInAmount;

    @Column(precision = 38, scale = 6)
    private BigDecimal adjustOutQty;
    @Column(precision = 38, scale = 6)
    private BigDecimal adjustOutAmount;

    private String level;
}
