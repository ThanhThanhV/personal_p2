package com.xdp.scm_inv.sdk.dto;

import com.xdp.lib.utils.MapperUtils;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Date;
import java.util.List;
import java.util.Map;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Lich su Hang hoa tai Nha may
public class ItemSiteHistoryDTO extends XDPBaseDTO {

    String type; // Type tu LOT (available, po, so, etc.)

    Long siteId;

    Long itemId;

    Long invHeaderId;

    String unit;

    Double available;

    Double lastCost;

    Double averageCost;

    Double standardCost;

    List<Long> transactionIds;

    Map<String, Object> oldData;

    public ItemSiteHistoryDTO(Long id, Long siteId, Long itemId, Long invHeaderId,
                              String type, String unit, Double available, Double lastCost, Double averageCost,
                              Double standardCost, List<Long> transactionIds, Map<String, Object> oldData,
                              Long companyId, Date createDate, String createBy, Date modifiedDate,
                              String updateBy, Long version, Integer status) {
        this.id = id;
        this.siteId = siteId;
        this.itemId = itemId;
        this.invHeaderId = invHeaderId;
        this.type = type;
        this.unit = unit;
        this.available = available;
        this.lastCost = lastCost;
        this.averageCost = averageCost;
        this.standardCost = standardCost;
        this.transactionIds = transactionIds;
        this.oldData = oldData;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public static ItemSiteHistoryDTO buildHistory(ItemSiteDTO itemSiteDTO, Map<String, Object> oldData) {
        ItemSiteHistoryDTO itemSiteHistoryDTO = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
        itemSiteHistoryDTO.setId(null);
        itemSiteHistoryDTO.setVersion(0L);
        itemSiteHistoryDTO.setNew(true);

        if (ObjectUtils.isNotEmpty(oldData)) {
            itemSiteHistoryDTO.setOldData(oldData);
        }

        return itemSiteHistoryDTO;
    }

}
