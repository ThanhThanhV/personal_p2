package com.xdp.scm_inv.sdk.dto;

import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Lich su Hang hoa tai Nha may
public class ItemSiteHistoryDTO extends XDPBaseDTO {

    Long itemSiteId;

    String type; // Type tu LOT (available, po, so, etc.)

    Long siteId;

    Long itemId;

    Long invHeaderId;

    String unit;

    Double quantity;

    Double available;

    Double lastCost;

    Double averageCost;

    Double standardCost;

    String week;

    String action;

    String command;

    List<Long> transactionIds;

    Map<String, Object> oldData;

    public ItemSiteHistoryDTO(Long id, Long itemSiteId, Long siteId, Long itemId, Long invHeaderId,
                              String type, String unit, Double quantity, Double available, Double lastCost, Double averageCost,
                              Double standardCost, String week, String action, String command, List<Long> transactionIds, Map<String, Object> oldData,
                              Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                              String updateBy, Long version, Integer status) {
        this.id = id;
        this.itemSiteId = itemSiteId;
        this.siteId = siteId;
        this.itemId = itemId;
        this.invHeaderId = invHeaderId;
        this.type = type;
        this.unit = unit;
        this.quantity = quantity;
        this.available = available;
        this.lastCost = lastCost;
        this.averageCost = averageCost;
        this.standardCost = standardCost;
        this.week = week;
        this.action = action;
        this.command = command;
        this.transactionIds = transactionIds;
        this.oldData = oldData;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public static ItemSiteHistoryDTO buildHistoryCancelGR(
            InvHeaderDTO headerDTO,
            ItemSiteDTO itemSiteDTO,
            ItemSiteDTO oldItemSiteDTO
    ) {
        return initHistory(headerDTO, itemSiteDTO, oldItemSiteDTO, ApplicationConstants.Command.DECREASE.name());
    }

    public static ItemSiteHistoryDTO buildHistoryCancelGI(
            InvHeaderDTO headerDTO,
            ItemSiteDTO itemSiteDTO,
            ItemSiteDTO oldItemSiteDTO
    ) {
        return initHistory(headerDTO, itemSiteDTO, oldItemSiteDTO, ApplicationConstants.Command.INCREASE.name());
    }

    public static ItemSiteHistoryDTO initHistory(
            InvHeaderDTO headerDTO,
            ItemSiteDTO itemSiteDTO,
            ItemSiteDTO oldItemSiteDTO,
            String command
    ) {
        ItemSiteHistoryDTO history = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
        history.setId(SnowflakeId.getInstance().nextId());
        history.setItemSiteId(itemSiteDTO.getId());
        history.setVersion(0L);
        history.setNew(true);

        if (ObjectUtils.isNotEmpty(oldItemSiteDTO)) {
            history.setOldData(ItemSiteDTO.buildOldData(oldItemSiteDTO));
        }

        history.setInvHeaderId(headerDTO.getId());
        history.setType(headerDTO.getTransType());
        history.setAction(headerDTO.getTransaction());
        history.setCommand(command);
        history.setWeek(DateUtils.getWeekCurrent());

        return history;
    }

    public static ItemSiteHistoryDTO buildHistory(InvHeaderDTO headerDTO,
                                                  ItemSiteDTO itemSiteDTO,
                                                  Map<String, Object> oldData,
                                                  boolean increase) {
        ItemSiteHistoryDTO history = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
        history.setId(SnowflakeId.getInstance().nextId());
        history.setItemSiteId(itemSiteDTO.getId());
        history.setVersion(0L);
        history.setNew(true);

        if (ObjectUtils.isNotEmpty(oldData)) {
            history.setOldData(oldData);
        }

        history.setInvHeaderId(headerDTO.getId());
        history.setType(headerDTO.getTransType());
        history.setAction(headerDTO.getTransaction());
        history.setCommand(getCommand(increase));
        history.setWeek(DateUtils.getWeekCurrent());

        return history;
    }

    public static ItemSiteHistoryDTO buildHistory(InvHeaderDTO headerDTO,
                                                  ItemSiteDTO itemSiteDTO,
                                                  Map<String, Object> oldData
    ) {
        ItemSiteHistoryDTO history = MapperUtils.copy(itemSiteDTO, new ItemSiteHistoryDTO());
        history.setId(SnowflakeId.getInstance().nextId());
        history.setItemSiteId(itemSiteDTO.getId());
        history.setVersion(0L);
        history.setNew(true);

        if (ObjectUtils.isNotEmpty(oldData)) {
            history.setOldData(oldData);
        }

        history.setInvHeaderId(headerDTO.getId());
        history.setType(headerDTO.getTransType());
        history.setAction(headerDTO.getTransaction());
        history.setCommand(getCommand(headerDTO.getTransaction()));
        history.setWeek(DateUtils.getWeekCurrent());

        return history;
    }

    private static String getCommand(String type) {
        return (Objects.equals(type, ApplicationConstants.TransactionType.GI.getValue())
                || Objects.equals(type, ApplicationConstants.TransactionType.ADJ_OUT.getValue()))
                ? ApplicationConstants.Command.DECREASE.name()
                : ApplicationConstants.Command.INCREASE.name();
    }

    private static String getCommand(boolean increase) {
        return (increase)
                ? ApplicationConstants.Command.INCREASE.name()
                : ApplicationConstants.Command.DECREASE.name();
    }

}
