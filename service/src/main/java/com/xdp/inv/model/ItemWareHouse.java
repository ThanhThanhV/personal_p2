package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.LotWarehouseStatistic;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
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
        @Index(name = "item_warehouse_item_idx", columnList = "companyId, itemId"),
        @Index(name = "item_warehouse_warehouse_idx", columnList = "companyId, warehouseId"),
        @Index(name = "item_warehouse_site_idx", columnList = "companyId, siteId"),
        @Index(name = "item_warehouse_item_warehouse_idx", columnList = "companyId, itemId, warehouseId"),
        @Index(name = "item_warehouse_item_site_idx", columnList = "companyId, itemId, siteId"),
        @Index(name = "item_warehouse_site_warehouse_idx", columnList = "companyId, siteId, warehouseId"),
        @Index(name = "item_warehouse_type_idx", columnList = "companyId, type"),
        @Index(name = "item_warehouse_status_idx", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemWareHouse extends PersistableEntity<Long> {
    @Id
    private Long id;
    private Long warehouseId;
    private Long siteId;
    private Long itemId;
    private String unit;
    private Double available;
    //available, po, so, hand

    private String type;

    public static ItemWareHouse of(RequestContext context, LotWarehouseStatistic statistic) {
        return ItemWareHouse.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .status(ApplicationConstants.ENTITY_ACTIVE) // Active status
                .itemId(statistic.getItemId())
                .siteId(statistic.getSiteId())
                .type(statistic.getType()) // Sử dụng type từ lot
                .warehouseId(statistic.getWarehouseId())
                .available(statistic.getAvailable()) // Số lượng từ 1 lot riêng lẻ
                .unit(statistic.getUnit()) // Unit từ lot
                .build();
    }

    public static ItemWareHouse of(RequestContext context, Long siteId, Long warehouseId, Long itemId, String unit, Double available) {
        return ItemWareHouse.builder()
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

    public static ItemWareHouse of(RequestContext context, Long siteId, Long warehouseId, Long itemId, String unit, String type, Double available) {
        return ItemWareHouse.builder()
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
                .type(type) // Sử dụng type từ lot
                .available(available) // Số lượng đã tổng hợp từ tất cả lot cùng type
                .build();
    }


}
