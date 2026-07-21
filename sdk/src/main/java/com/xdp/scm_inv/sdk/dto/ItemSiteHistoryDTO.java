package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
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

    @Schema(description = "ID vật tư/hàng hóa nhà máy")
    Long itemSiteId;

    @Schema(description = "Loại số lượng tồn kho", example = "available")
    String type; // Type tu LOT (available, po, so, etc.)

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    BigDecimal available;

    @Schema(description = "Last giá vốn")
    BigDecimal lastCost;

    @Schema(description = "Average giá vốn")
    BigDecimal averageCost;

    @Schema(description = "Giá tiêu chuẩn")
    BigDecimal standardCost;

    @Schema(description = "Week")
    String week;

    @Schema(description = "Action")
    String action;

    @Schema(description = "Command")
    String command;

    @Schema(description = "Transaction ids")
    List<Long> transactionIds;

    @Schema(description = "Old data")
    Map<String, Object> oldData;

    public ItemSiteHistoryDTO(Long id, Long itemSiteId, Long siteId, Long itemId,
                              String siteCode, String itemCode, Long invHeaderId,
                              String type, String unit, BigDecimal quantity, BigDecimal available, BigDecimal lastCost, BigDecimal averageCost,
                              BigDecimal standardCost, String week, String action, String command, List<Long> transactionIds, Map<String, Object> oldData,
                              Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                              String updateBy, Long version, Integer status) {
        this.id = id;
        this.itemSiteId = itemSiteId;
        this.siteId = siteId;
        this.itemId = itemId;
        this.siteCode = siteCode;
        this.itemCode = itemCode;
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
        fillReferenceIds(history, itemSiteDTO);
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
        fillReferenceIds(history, itemSiteDTO);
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
        fillReferenceIds(history, itemSiteDTO);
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

    private static void fillReferenceIds(
            ItemSiteHistoryDTO history,
            ItemSiteDTO itemSiteDTO
    ) {
        history.setItemId(itemSiteDTO.getItemId());
        history.setSiteId(itemSiteDTO.getSiteId());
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
