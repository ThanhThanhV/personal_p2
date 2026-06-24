/*
package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;


@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "warehouse_metrics_site_code_idx", columnList = "companyId, siteCode"),
        @Index(name = "warehouse_metrics_warehouse_code_idx", columnList = "companyId, warehouseCode"),
        @Index(name = "warehouse_metrics_item_code_idx", columnList = "companyId, itemCode"),
        @Index(name = "warehouse_metrics_period_idx", columnList = "companyId, period"),
        @Index(name = "warehouse_metrics_type_idx", columnList = "companyId, type"),
        @Index(name = "warehouse_metrics_scope_idx", columnList = "companyId, scope"),
        @Index(name = "warehouse_metrics_status_idx", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class WarehouseMetrics extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;
    @Deprecated
    private Long siteId;
    private String siteCode;

    @Deprecated
    private Long warehouseId;
    private String warehouseCode;

    @Deprecated
    private Long itemId;
    private String itemCode;
    private String period;

    */
/**
     * Transaction types:
     * GI - Goods Issues
     * GR - Goods Receiver
     * TI - Transfer In
     * TO - Transfer Out
     * ADJ - Adjustment
     * CYC - Cycle Count
     *//*

    private String type;

    */
/**
     * Scope types:
     * PTD - Period-to-Instant
     * YTD - Year-to-Instant
     * MTD - Month-to-Instant
     * QTD - Quarter-to-Instant
     *//*

    private String scope;

    private Double quantity;
    private Double cost;

    // Additional metrics
    private Long transactionCount;
    private String unit;

    @Column(columnDefinition = "text")
    private String description;

}
*/
