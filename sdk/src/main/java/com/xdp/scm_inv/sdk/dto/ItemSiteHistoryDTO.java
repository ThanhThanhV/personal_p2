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
// Lich su Hang hoa tai Nha may
public class ItemSiteHistoryDTO extends XDPBaseDTO {

    Long siteId;

    Long itemId;

    String type; // Type tu LOT (available, po, so, etc.)

    String unit;

    Double available;

    Double lastCost;

    Double averageCost;

    Double standardCost;


    public ItemSiteHistoryDTO(Long id, Long siteId, Long itemId, String type, String unit,
                              Double available, Double lastCost, Double averageCost, Double standardCost,
                              Long companyId, Date createDate, String createBy, Date modifiedDate,
                              String updateBy, Long version, Integer status) {
        this.id = id;
        this.siteId = siteId;
        this.itemId = itemId;
        this.type = type;
        this.unit = unit;
        this.available = available;
        this.lastCost = lastCost;
        this.averageCost = averageCost;
        this.standardCost = standardCost;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
