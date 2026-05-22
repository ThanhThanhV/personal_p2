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
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Lich su Hang hoa trong kho
public class ItemWarehouseHistoryDTO extends XDPBaseDTO {

    Long itemWarehouseId;

    String type; // Type tu LOT (available, po, so, etc.)

    Long warehouseId;
    String warehouseCode;
    String warehouseName;

    Long locationId;
    String locationCode;
    String locationType;
    String locationName;

    Long siteId;

    Long itemId;

    Long invHeaderId;

    Long invTransactionId;

    Long lotTransactionId;

    String unit;

    Instant transDate;

    Double quantity;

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

    // Chung tu huy
    Boolean cancelled;

    String week;

    String action;

    String command;

    Map<String, Object> oldData;

    public ItemWarehouseHistoryDTO(Long id, Long itemWarehouseId, Long warehouseId, String warehouseCode, String warehouseName,
                                   Long locationId, String locationCode, String locationType, String locationName,
                                   Long siteId, Long itemId, Long invHeaderId, Long invTransactionId, Long lotTransactionId, String unit,
                                   Instant transDate, Double quantity, Double available, Double onHand,
                                   Double allocated, Double allocatedSo, Double allocatedGi,
                                   Boolean cancelled, String week, String action, String command, Map<String, Object> oldData,
                                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                                   String updateBy, Long version, Integer status) {
        this.id = id;
        this.itemWarehouseId = itemWarehouseId;
        this.warehouseId = warehouseId;
        this.warehouseCode = warehouseCode;
        this.warehouseName = warehouseName;
        this.locationId = locationId;
        this.locationCode = locationCode;
        this.locationType = locationType;
        this.locationName = locationName;
        this.siteId = siteId;
        this.itemId = itemId;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotTransactionId = lotTransactionId;
        this.unit = unit;
        this.transDate = transDate;
        this.quantity = quantity;
        this.available = available;
        this.onHand = onHand;
        this.allocated = allocated;
        this.allocatedSo = allocatedSo;
        this.allocatedGi = allocatedGi;
        this.cancelled = cancelled;
        this.week = week;
        this.action = action;
        this.command = command;
        this.oldData = oldData;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    private static ItemWarehouseHistoryDTO initHistory(
            ItemWarehouseDTO source,
            InvHeaderDTO headerDTO
    ) {
        return initHistory(source, headerDTO, getCommand(headerDTO.getTransaction()));
    }

    private static ItemWarehouseHistoryDTO initHistory(
            ItemWarehouseDTO source,
            InvHeaderDTO headerDTO,
            String command
    ) {
        ItemWarehouseHistoryDTO history =
                MapperUtils.copy(source, new ItemWarehouseHistoryDTO());

        history.setId(SnowflakeId.getInstance().nextId());
        history.setItemWarehouseId(source.getId());
        history.setVersion(0L);
        history.setNew(true);

        history.setInvHeaderId(headerDTO.getId());
        history.setTransDate(headerDTO.getTransDate());
        history.setType(headerDTO.getTransType());
        history.setAction(headerDTO.getTransaction());
        history.setCommand(command);
        history.setWeek(DateUtils.getWeekCurrent());

        return history;
    }

    private static void fillTransaction(
            ItemWarehouseHistoryDTO history,
            LotTransactionDTO lotTransactionDTO
    ) {
        history.setInvTransactionId(lotTransactionDTO.getInvTransactionId());
        history.setLotTransactionId(lotTransactionDTO.getId());
        history.setQuantity(lotTransactionDTO.getQuantity());
    }

    private static void fillTransaction(
            ItemWarehouseHistoryDTO history,
            InvTransactionDTO invTransactionDTO
    ) {
        history.setInvTransactionId(invTransactionDTO.getId());
        history.setQuantity(invTransactionDTO.getBaseQuantity());
    }

    private static void fillOldData(
            ItemWarehouseHistoryDTO history,
            ItemWarehouseDTO oldDTO
    ) {
        if (ObjectUtils.isNotEmpty(oldDTO)) {
            history.setOldData(buildOldData(oldDTO));
        }
    }

    public static ItemWarehouseHistoryDTO buildHistoryChange(
            ItemWarehouseDTO dto,
            InvHeaderDTO headerDTO,
            LotTransactionDTO lotTransactionDTO
    ) {
        ItemWarehouseHistoryDTO history = initHistory(dto, headerDTO);
        fillTransaction(history, lotTransactionDTO);
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistoryChange(
            ItemWarehouseDTO oldDTO,
            ItemWarehouseDTO newDTO,
            InvHeaderDTO headerDTO,
            LotTransactionDTO lotTransactionDTO,
            boolean increase
    ) {
        ItemWarehouseHistoryDTO history = initHistory(newDTO, headerDTO);
        history.setCommand(getCommand(increase));
        fillOldData(history, oldDTO);
        fillTransaction(history, lotTransactionDTO);
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistoryGR(
            InvHeaderDTO headerDTO,
            ItemWarehouseDTO dto,
            LotMasterDTO lotMasterDTO,
            Map<Long, Long> lotWithTransactionByMap
    ) {
        ItemWarehouseHistoryDTO history = initHistory(dto, headerDTO);

        Long transactionId =
                lotWithTransactionByMap.getOrDefault(
                        lotMasterDTO.getId(),
                        lotMasterDTO.getInvTransactionId()
                );

        history.setInvTransactionId(transactionId);
        history.setQuantity(lotMasterDTO.getQuantity());

        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistory(
            InvHeaderDTO headerDTO,
            LotTransactionDTO lotTransactionDTO,
            ItemWarehouseDTO newDTO,
            ItemWarehouseDTO oldDTO
    ) {
        ItemWarehouseHistoryDTO history = initHistory(newDTO, headerDTO);
        fillOldData(history, oldDTO);
        fillTransaction(history, lotTransactionDTO);
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistoryCancelGR(
            InvHeaderDTO headerDTO,
            InvTransactionDTO invTransactionDTO,
            ItemWarehouseDTO newDTO,
            ItemWarehouseDTO oldDTO
    ) {
        ItemWarehouseHistoryDTO history = initHistory(newDTO, headerDTO, ApplicationConstants.Command.DECREASE.name());
        history.setCancelled(true);

        fillOldData(history, oldDTO);
        fillTransaction(history, invTransactionDTO);
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistoryCancelGI(
            InvHeaderDTO headerDTO,
            LotTransactionDTO lotTransactionDTO,
            ItemWarehouseDTO newDTO,
            ItemWarehouseDTO oldDTO
    ) {
        ItemWarehouseHistoryDTO history = initHistory(newDTO, headerDTO, ApplicationConstants.Command.INCREASE.name());
        history.setCancelled(true);

        fillOldData(history, oldDTO);
        fillTransaction(history, lotTransactionDTO);
        return history;
    }

    public static Map<String, Object> buildOldData(ItemWarehouseDTO dto) {
        if (ObjectUtils.isEmpty(dto)) {
            return Map.of();
        }

        // Sinh history truoc khi thay doi du lieu cu
        Map<String, Object> oldData = new HashMap<>();
        oldData.put("id", dto.getId());
        oldData.put("available", dto.getAvailable());
        oldData.put("onHand", dto.getOnHand());
        oldData.put("allocated", dto.getAllocated());
        oldData.put("allocatedSo", dto.getAllocatedSo());
        oldData.put("allocatedGi", dto.getAllocatedGi());

        return oldData;
    }

    private static String getCommand(String type) {
        return (Objects.equals(type, ApplicationConstants.TransactionType.GI.getValue())
                || Objects.equals(type, ApplicationConstants.TransactionType.ADJ_OUT.getValue()))
                ? ApplicationConstants.Command.DECREASE.name()
                : ApplicationConstants.Command.INCREASE.name();
    }

    private static String getCommand(boolean increase) {
        return (increase) ? ApplicationConstants.Command.INCREASE.name() : ApplicationConstants.Command.DECREASE.name();
    }

}
