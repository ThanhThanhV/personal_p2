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
                                "siteId",
                                "warehouseId",
                                "locationType",
                                "locationId",
                                "itemId"
                        }
                )
        },
        indexes = {
                @Index(
                        name = "warehouse_monthly_summary_idx_main",
                        columnList = "companyId, monthDate, siteId, warehouseId, locationType, locationId, itemId"
                ),
                @Index(
                        name = "warehouse_monthly_summary_idx_item",
                        columnList = "companyId, itemId, monthDate"
                ),
                @Index(
                        name = "warehouse_monthly_summary_idx_warehouse",
                        columnList = "companyId, warehouseId, monthDate"
                ),
                @Index(
                        name = "warehouse_monthly_summary_idx_location",
                        columnList = "companyId, warehouseId, locationId, monthDate"
                ),
                @Index(
                        name = "warehouse_monthly_summary_idx_site",
                        columnList = "companyId, siteId, monthDate"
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
    LocalDate monthDate; // Luôn là ngày đầu tháng, ví dụ 2026-05-01.

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    Long locationId;

    String locationType;

    @Column(nullable = false)
    Long itemId;

    String unit;

    // =========================
    // Quantity
    // =========================
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal openingQty = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal importQty = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal exportQty = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal closingQty = BigDecimal.ZERO;

    // =========================
    // Amount
    // =========================
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal openingAmount = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal importAmount = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal exportAmount = BigDecimal.ZERO;

    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal closingAmount = BigDecimal.ZERO;

    // Giá bình quân của tồn cuối kỳ = closingAmount / closingQty, không lấy từ item_site.
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal averageCost = BigDecimal.ZERO;

    // Đánh dấu kỳ đã được rebuild/chốt thành công.
    @Builder.Default
    Boolean closed = false;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant closedDate;

}
