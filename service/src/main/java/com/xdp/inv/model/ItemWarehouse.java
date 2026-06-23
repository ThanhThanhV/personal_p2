package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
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
        @Index(name = "item_warehouse_idx_item_code", columnList = "companyId, itemCode"),
        @Index(name = "item_warehouse_idx_item_available_code", columnList = "companyId, itemCode, available"),
        @Index(name = "item_warehouse_idx_warehouse_code", columnList = "companyId, warehouseCode"),
        @Index(name = "item_warehouse_idx_location_code", columnList = "companyId, locationCode"),
        @Index(name = "item_warehouse_idx_site_code", columnList = "companyId, siteCode"),
        @Index(name = "item_warehouse_idx_item_warehouse_code", columnList = "companyId, itemCode, warehouseCode"),
        @Index(name = "item_warehouse_idx_item_site_code", columnList = "companyId, itemCode, siteCode"),
        @Index(name = "item_warehouse_idx_site_warehouse_code", columnList = "companyId, siteCode, warehouseCode"),
        @Index(name = "item_warehouse_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouse extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    @Deprecated
    Long warehouseId;

    String warehouseCode;

    @Deprecated
    Long locationId;

    String locationCode;

    String locationType;

    @Deprecated
    Long siteId;

    String siteCode;

    @Deprecated
    Long itemId;

    String itemCode;

    String unit;

    // Ton kho thuc te = onHand - allocated
    Double available;

    // So luong hang thuc te
    Double onHand;

    // So luong giu
    Double allocated;

    // So luong giu cua Don ban hang
    @Builder.Default
    Double allocatedSo = 0D;

    // So luong giu cua Xuat kho
    @Builder.Default
    Double allocatedGi = 0D;

    // So luong PO con lai
    @Builder.Default
    Double quantityPo = 0D;

    // So luong PP con lai
    @Builder.Default
    Double quantityPp = 0D;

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

}
