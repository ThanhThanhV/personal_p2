/*
package com.xdp.inv.model;

// import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.BaseEntity;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "warehouse_summary_site_code_idx", columnList = "companyId, siteCode"),
        @Index(name = "warehouse_summary_warehouse_code_idx", columnList = "companyId, warehouseCode"),
        @Index(name = "warehouse_summary_item_code_idx", columnList = "companyId, itemCode"),
        // @Index(name = "warehouse_summary_period_idx", columnList = "companyId, period"),
        @Index(name = "warehouse_summary_unq", columnList = "companyId, siteCode, warehouseCode, itemCode, month", unique = true),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class WarehouseSummary extends BaseEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    private Long companyId;

    */
/*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*//*

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant createDate;

    @Deprecated
    private Long siteId; // nha may
    private String siteCode;

    @Deprecated
    private Long warehouseId; // kho
    private String warehouseCode;

    @Deprecated
    private Long itemId; // hang hoa
    private String itemCode;
    private String unit;
    private Double quantity;

    private Double exportQuantity;
    private Double importQuantity;
    private Double initialQuantity;
    private String month; // mm-yyyy

    public static WarehouseSummary of(Long companyId, Long siteId, Long warehouseId, Long itemId, String unit, Double quantity, String month) {
        return WarehouseSummary.builder()
                .companyId(companyId)
                .createDate(Instant.now())
                .siteId(siteId)
                .warehouseId(warehouseId)
                .itemId(itemId)
                .unit(unit)
                .quantity(quantity)
                .exportQuantity(0D)
                .importQuantity(0D)
                .initialQuantity(0D)
                .month(month)
                .build();
    }


}
*/
