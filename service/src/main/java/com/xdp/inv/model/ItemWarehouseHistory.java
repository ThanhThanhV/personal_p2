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
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_warehouse_history_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "item_warehouse_history_idx_item_warehouse_id", columnList = "companyId, itemId, warehouseId"),
        @Index(name = "item_warehouse_history_idx_item_site_id", columnList = "companyId, itemId, siteId"),
        @Index(name = "item_warehouse_history_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseHistory extends PersistableEntity<Long> {

    @Id
    Long id;

    Long warehouseId;

    Long siteId;

    Long itemId;

    String unit;

    // Ton kho thuc te = onHand - allocated
    Double available;

    // So luong hang thuc té
    Double onHand;

    // Hang giu cho
    Double allocated;

    public static ItemWarehouseHistory of(RequestContext context, LotWarehouseStatistic statistic) {
        return ItemWarehouseHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .status(ApplicationConstants.STATE_ACTIVE) // Active status
                .itemId(statistic.getItemId())
                .siteId(statistic.getSiteId())
                .warehouseId(statistic.getWarehouseId())
                .available(statistic.getAvailable()) // So luong tu 1 lot rieng le
                .unit(statistic.getUnit()) // Unit tu lot
                .build();
    }

    public static ItemWarehouseHistory of(RequestContext context, Long siteId, Long warehouseId, Long itemId, String unit, Double available) {
        return ItemWarehouseHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .status(ApplicationConstants.STATE_ACTIVE)
                .itemId(itemId)
                .unit(unit)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .available(available)
                .build();
    }

    public static ItemWarehouseHistory of(RequestContext context, Long siteId, Long warehouseId, Long itemId, String unit, String type, Double available) {
        return ItemWarehouseHistory.builder()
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
                .available(available) // So luong da tong hop tu tat ca Lot cung type
                .build();
    }

    public static ItemWarehouseHistory buildHistory(RequestContext context, ItemWarehouse itemWarehouse, boolean beforeChange) {
        ItemWarehouseHistory history = ItemWarehouseHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .itemId(itemWarehouse.getItemId())
                .unit(itemWarehouse.getUnit())
                .siteId(itemWarehouse.getSiteId())
                .warehouseId(itemWarehouse.getWarehouseId())
                .available(itemWarehouse.getAvailable())
                .onHand(itemWarehouse.getOnHand())
                .allocated(itemWarehouse.getAllocated())
                .build();

        if (beforeChange) {
            history.setAvailable(-itemWarehouse.getAvailable());
            history.setOnHand(-itemWarehouse.getOnHand());
            history.setAllocated(-itemWarehouse.getAllocated());
        }

        return history;
    }

}
