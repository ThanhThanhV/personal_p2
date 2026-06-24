package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "warehouse_monthly_summary",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "warehouse_monthly_summary_unq",
                        columnNames = {
                                "companyId",
                                "monthDate",
                                "siteCode",
                                "warehouseCode",
                                "locationCode",
                                "itemCode"
                        }
                )
        },
        indexes = {
                @Index(
                        name = "warehouse_monthly_summary_idx_main",
                        columnList = "companyId, monthDate, siteCode, warehouseCode, locationCode, itemCode"
                ),
                @Index(
                        name = "warehouse_monthly_summary_idx_item",
                        columnList = "companyId, itemCode, monthDate"
                ),
                @Index(
                        name = "warehouse_monthly_summary_idx_warehouse",
                        columnList = "companyId, warehouseCode, monthDate"
                ),
                @Index(
                        name = "warehouse_monthly_summary_idx_location",
                        columnList = "companyId, warehouseCode, locationCode, monthDate"
                ),
                @Index(
                        name = "warehouse_monthly_summary_idx_site",
                        columnList = "companyId, siteCode, monthDate"
                ),
                @Index(
                        name = "warehouse_monthly_summary_idx_status",
                        columnList = "companyId, status"
                )
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseMonthlySummary extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    @Column(nullable = false)
    LocalDate monthDate; // luôn là ngày đầu tháng: 2026-05-01

    @Deprecated
    @Column(nullable = false)
    Long siteId;

    String siteCode;

    @Deprecated
    @Column(nullable = false)
    Long warehouseId;

    String warehouseCode;

    @Deprecated
    @Column(nullable = false)
    Long locationId;

    String locationCode;

    String locationType;

    @Deprecated
    @Column(nullable = false)
    Long itemId;

    String itemCode;

    String unit;

    // =========================
    // Quantity
    // =========================
    @Builder.Default
    @Column(precision = 20, scale = 6)
    BigDecimal openingQty = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 20, scale = 6)
    BigDecimal importQty = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 20, scale = 6)
    BigDecimal exportQty = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 20, scale = 6)
    BigDecimal closingQty = BigDecimal.ZERO;

    // =========================
    // Amount
    // =========================
    @Builder.Default
    @Column(precision = 20, scale = 6)
    BigDecimal openingAmount = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 20, scale = 6)
    BigDecimal importAmount = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 20, scale = 6)
    BigDecimal exportAmount = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 20, scale = 6)
    BigDecimal closingAmount = BigDecimal.ZERO;

    // Gia binh quan cuoi ky
    @Builder.Default
    @Column(precision = 20, scale = 6)
    BigDecimal averageCost = BigDecimal.ZERO;

    // Danh dau da chot ky hay chua
    @Builder.Default
    Boolean closed = false;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant closedDate;

}