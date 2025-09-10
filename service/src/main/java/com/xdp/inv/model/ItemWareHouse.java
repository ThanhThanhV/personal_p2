package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.LotWarehouseStatistic;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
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
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemWareHouse extends PersistableEntity<Long> {
    @Id
    private Long id;
    private Long warehouseId;
    private Long siteId;
    private Long itemId;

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
                .status(1) // Active status
                .itemId(statistic.getItemId())
                .siteId(statistic.getSiteId())
                .type(statistic.getType()) // Sử dụng type từ lot
                .warehouseId(statistic.getWarehouseId())
                .available(statistic.getAvailable()) // Số lượng từ 1 lot riêng lẻ
                .build();
    }

    public static ItemWareHouse of(RequestContext context, Long siteId, Long warehouseId, Long itemId, Double available) {
        return ItemWareHouse.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .status(1)
                .itemId(itemId)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .available(available)
                .build();
    }

    public static ItemWareHouse of(RequestContext context, Long siteId, Long warehouseId, Long itemId, String type, Double available) {
        return ItemWareHouse.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .status(1)
                .itemId(itemId)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .type(type) // Sử dụng type từ lot
                .available(available) // Số lượng đã tổng hợp từ tất cả lot cùng type
                .build();
    }

}
