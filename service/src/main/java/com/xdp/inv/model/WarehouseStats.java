/*
package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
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
        @Index(name = "warehouse_stats_site_code_idx", columnList = "companyId, siteCode"),
        @Index(name = "warehouse_stats_warehouse_code_idx", columnList = "companyId, warehouseCode"),
        @Index(name = "warehouse_stats_item_code_idx", columnList = "companyId, itemCode"),
        @Index(name = "warehouse_stats_period_idx", columnList = "companyId, period"),
        @Index(name = "warehouse_stats_status_idx", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class WarehouseStats extends PersistableEntity<Long> {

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

    // Beginning of period values
    private Double beginningCost;
    private Double beginningQuantity;

    // End of period values
    private Double endingCost;
    private Double endingQuantity;

    // Transaction totals for the period
    private Double totalInQuantity;
    private Double totalOutQuantity;
    private Double totalInCost;
    private Double totalOutCost;

    // Transaction counts
    private Long totalInTransactions;
    private Long totalOutTransactions;

    // Additional metrics
    private Double averageCost;
    private Double turnoverRate;
    private String lastTransactionDate;
}
*/
