package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Date;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Lich su Hang hoa trong kho
public class ItemWarehouseHistoryDTO extends XDPBaseDTO {

    Long warehouseId;

    Long siteId;

    Long itemId;

    String unit;

    // Ton kho thuc te = onHand - allocated
    Double available;

    // So luong hang thuc te
    Double onHand;

    // Hang giu cho
    Double allocated;

    public ItemWarehouseHistoryDTO(Long id, Long warehouseId, Long siteId, Long itemId, String unit,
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

}
