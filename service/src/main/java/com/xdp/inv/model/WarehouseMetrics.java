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
        @Index(name = "warehouse_metrics_site_id_idx", columnList = "companyId, siteId"),
        @Index(name = "warehouse_metrics_warehouse_id_idx", columnList = "companyId, warehouseId"),
        @Index(name = "warehouse_metrics_item_id_idx", columnList = "companyId, itemId"),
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
    private Long siteId;

    private Long warehouseId;

    private Long itemId;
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
