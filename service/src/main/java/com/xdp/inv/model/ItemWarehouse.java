package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_warehouse_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "item_warehouse_idx_item_available_id", columnList = "companyId, itemId, available"),
        @Index(name = "item_warehouse_idx_warehouse_id", columnList = "companyId, warehouseId"),
        @Index(name = "item_warehouse_idx_location_id", columnList = "companyId, locationId"),
        @Index(name = "item_warehouse_idx_site_id", columnList = "companyId, siteId"),
        @Index(name = "item_warehouse_idx_item_warehouse_id", columnList = "companyId, itemId, warehouseId"),
        @Index(name = "item_warehouse_idx_item_site_id", columnList = "companyId, itemId, siteId"),
        @Index(name = "item_warehouse_idx_site_warehouse_id", columnList = "companyId, siteId, warehouseId"),
        @Index(name = "item_warehouse_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouse extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    Long locationId;

    String locationType;

    String unit;

    // Ton kho thuc te = onHand - allocated
    @Column(precision = 38, scale = 6)
    BigDecimal available;

    // So luong hang thuc te
    @Column(precision = 38, scale = 6)
    BigDecimal onHand;

    // So luong giu
    @Column(precision = 38, scale = 6)
    BigDecimal allocated;

    // So luong giu cua Don ban hang
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal allocatedSo = BigDecimal.ZERO;

    // So luong giu cua Xuat kho
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal allocatedGi = BigDecimal.ZERO;

    // So luong giu cua Dieu chuyen kho
    @Builder.Default
    BigDecimal allocatedTransfer = BigDecimal.ZERO;

    // So luong PO con lai
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal quantityPo = BigDecimal.ZERO;

    // So luong PP con lai
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal quantityPp = BigDecimal.ZERO;

}
