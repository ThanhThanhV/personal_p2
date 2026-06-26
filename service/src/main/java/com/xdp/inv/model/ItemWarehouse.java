package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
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

    String warehouseCode;

    String locationCode;

    String locationType;

    String siteCode;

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

}
