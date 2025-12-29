package com.xdp.scm_inv.sdk.dto;

import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Hang hoa tai Nha may
public class ItemSiteDTO extends XDPBaseDTO {

    Long siteId;

    Long itemId;

    String type; // Type tu LOT (available, po, so, etc.)

    String unit;

    Double available;

    Double lastCost;

    Double averageCost;

    Double standardCost;

    String description;

    public ItemSiteDTO(Long id, Long siteId, Long itemId, String type, String unit,
                       Double available, Double lastCost, Double averageCost, Double standardCost, String description,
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
        this.description = description;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public static String buildKey(boolean isCompany, LotMasterDTO dto) {
        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

    public static Map<String, Object> buildOldData(ItemSiteDTO dto) {
        Map<String, Object> oldData = new HashMap<>();

        // Them vao History cu
        oldData.put("id", dto.getId());
        oldData.put("available", dto.getAvailable());
        oldData.put("lastCost", dto.getLastCost());
        oldData.put("averageCost", dto.getAverageCost());
        oldData.put("standardCost", dto.getStandardCost());

        return oldData;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ItemSiteDTO that)) return false;
        return Objects.equals(unit, that.unit)
                && Objects.equals(itemId, that.itemId)
                && Objects.equals(siteId, that.siteId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(unit, itemId, siteId);
    }

}
