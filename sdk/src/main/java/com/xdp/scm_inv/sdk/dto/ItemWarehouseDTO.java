package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Date;
import java.util.Objects;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Hang hoa trong kho
public class ItemWarehouseDTO extends XDPBaseDTO {

    Long warehouseId;
    String warehouseCode;
    String warehouseName;

    Long siteId;
    String siteCode;
    String siteName;

    Long itemId;
    String itemCode;
    String itemName;

    String unit;

    // Ton kho thuc te = onHand - allocated
    Double available;

    // So luong hang thuc te
    Double onHand;

    // Ton kho nho nhat
    Integer minOnHand;

    // Ton kho lon nhat
    Integer maxOnHand;

    // Hang giu cho
    Double allocated;

    public ItemWarehouseDTO(Long id, Long warehouseId, Long siteId, Long itemId, String unit,
                            Double available, Double onHand, Double allocated,
                            Long companyId, Date createDate, String createBy, Date modifiedDate,
                            String updateBy, Long version, Integer status) {
        this.id = id;
        this.warehouseId = warehouseId;
        this.siteId = siteId;
        this.itemId = itemId;
        this.unit = unit;
        this.available = available;
        this.onHand = onHand;
        this.allocated = allocated;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public ItemWarehouseDTO(Long id, Long warehouseId, String warehouseCode, String warehouseName,
                            Long siteId, String siteCode, String siteName,
                            Long itemId, String itemCode, String itemName,
                            String unit, Double available, Double onHand, Integer minOnHand, Integer maxOnHand, Double allocated,
                            Long companyId, Date createDate, String createBy, Date modifiedDate,
                            String updateBy, Long version, Integer status) {
        this.id = id;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.warehouseName = warehouseName;
        this.siteId = siteId;
        this.siteCode = siteCode;
        this.siteName = siteName;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.unit = unit;
        this.available = available;
        this.onHand = onHand;
        this.minOnHand = minOnHand;
        this.maxOnHand = maxOnHand;
        this.allocated = allocated;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ItemWarehouseDTO that)) return false;
        return Objects.equals(unit, that.unit)
                && Objects.equals(itemId, that.itemId)
                && Objects.equals(siteId, that.siteId)
                && Objects.equals(warehouseId, that.warehouseId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(unit, itemId, siteId, warehouseId);
    }

}
