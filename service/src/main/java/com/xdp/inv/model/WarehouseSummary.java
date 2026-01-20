package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.BaseEntity;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.util.Date;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "warehouse_summary_site_idx", columnList = "companyId, siteId"),
        @Index(name = "warehouse_summary_warehouse_idx", columnList = "companyId, warehouseId"),
        @Index(name = "warehouse_summary_item_idx", columnList = "companyId, itemId"),
        // @Index(name = "warehouse_summary_period_idx", columnList = "companyId, period"),
        @Index(name = "warehouse_summary_unq", columnList = "companyId, siteId, warehouseId, itemId, month", unique = true),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class WarehouseSummary extends BaseEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    private Long companyId;
    private Date createDate;
    private Long siteId; // nha may
    private Long warehouseId; // kho
    private Long itemId; // hang hoa
    private String unit;
    private Double quantity;

    private Double exportQuantity;
    private Double importQuantity;
    private Double initialQuantity;
    private String month; // mm-yyyy

    public static WarehouseSummary of(Long companyId, Long siteId, Long warehouseId, Long itemId, String unit, Double quantity, String month) {
        return WarehouseSummary.builder()
                .companyId(companyId)
                .createDate(new Date())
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
