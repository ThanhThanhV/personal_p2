package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.response.LotWarehouseStatistic;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_warehouse_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "item_warehouse_idx_item_available", columnList = "companyId, itemId, available"),
        @Index(name = "item_warehouse_idx_warehouse_id", columnList = "companyId, warehouseId"),
        @Index(name = "item_warehouse_idx_site_id", columnList = "companyId, siteId"),
        @Index(name = "item_warehouse_idx_item_warehouse_id", columnList = "companyId, itemId, warehouseId"),
        @Index(name = "item_warehouse_idx_item_site_id", columnList = "companyId, itemId, siteId"),
        @Index(name = "item_warehouse_idx_site_warehouse_id", columnList = "companyId, siteId, warehouseId"),
        @Index(name = "item_warehouse_idx_status", columnList = "companyId, status"),
        @Index(name = "item_warehouse_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouse extends PersistableEntity<Long> {

    @Id
    Long id;

    Long warehouseId;

    Long siteId;

    Long itemId;

    String unit;

    // Tồn kho thực tế = onHand - allocated
    Double available;

    // Số lượng hàng thực tế
    Double onHand;

    // Hàng giữ chỗ
    Double allocated;

    public static ItemWarehouse of(RequestContext context, LotWarehouseStatistic statistic) {
        return ItemWarehouse.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .status(ApplicationConstants.ENTITY_ACTIVE) // Active status
                .itemId(statistic.getItemId())
                .siteId(statistic.getSiteId())
                .warehouseId(statistic.getWarehouseId())
                .available(statistic.getAvailable()) // Số lượng từ 1 lot riêng lẻ
                .unit(statistic.getUnit()) // Unit từ lot
                .build();
    }

    public static ItemWarehouse of(RequestContext context, Long siteId, Long warehouseId, Long itemId, String unit, Double available) {
        return ItemWarehouse.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .itemId(itemId)
                .unit(unit)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .available(available)
                .build();
    }

    public static ItemWarehouse of(RequestContext context, Long siteId, Long warehouseId, Long itemId, String unit, String type, Double available) {
        return ItemWarehouse.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .itemId(itemId)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .unit(unit)
                .available(available) // Số lượng đã tổng hợp từ tất cả lot cùng type
                .build();
    }

}
