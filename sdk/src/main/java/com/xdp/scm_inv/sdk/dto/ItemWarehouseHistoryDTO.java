package com.xdp.scm_inv.sdk.dto;

import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.*;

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

    Long siteId;

    Long itemId;

    Long invHeaderId;

    Long invTransactionId;

    Long lotTransactionId;

    String unit;

    Double quantity;

    // Ton kho thuc te = onHand - allocated
    Double available;

    // So luong hang thuc te
    Double onHand;

    // Hang giu cho
    Double allocated;

    String action;

    String command;

    Map<String, Object> oldData;

    public ItemWarehouseHistoryDTO(Long id, Long itemWarehouseId, Long warehouseId, Long siteId, Long itemId,
                                   Long invHeaderId, Long invTransactionId, Long lotTransactionId, String unit,
                                   Double quantity, Double available, Double onHand, Double allocated,
                                   String action, String command, Map<String, Object> oldData,
                                   Long companyId, Date createDate, String createBy, Date modifiedDate,
                                   String updateBy, Long version, Integer status) {
        this.id = id;
        this.itemWarehouseId = itemWarehouseId;
        this.warehouseId = warehouseId;
        this.siteId = siteId;
        this.itemId = itemId;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotTransactionId = lotTransactionId;
        this.unit = unit;
        this.quantity = quantity;
        this.available = available;
        this.onHand = onHand;
        this.allocated = allocated;
        this.action = action;
        this.command = command;
        this.oldData = oldData;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public static ItemWarehouseHistoryDTO buildHistoryAdjust(ItemWarehouseDTO dto,
                                                             InvHeaderDTO headerDTO,
                                                             LotTransactionDTO lotTransactionDTO) {
        ItemWarehouseHistoryDTO history = MapperUtils.copy(dto, new ItemWarehouseHistoryDTO());
        history.setId(SnowflakeId.getInstance().nextId());
        history.setItemWarehouseId(dto.getId());
        history.setVersion(0L);
        history.setNew(true);
        history.setInvTransactionId(lotTransactionDTO.getInvTransactionId());
        history.setLotTransactionId(lotTransactionDTO.getId());
        history.setQuantity(lotTransactionDTO.getQuantity());
        history.setInvHeaderId(headerDTO.getId());
        history.setType(headerDTO.getTransType());
        history.setAction(headerDTO.getTransaction());
        history.setCommand(getCommand(headerDTO.getTransaction()));
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistoryAdjust(ItemWarehouseDTO oldDTO,
                                                             ItemWarehouseDTO newDTO,
                                                             InvHeaderDTO headerDTO,
                                                             LotTransactionDTO lotTransactionDTO) {
        Map<String, Object> oldData = buildOldData(oldDTO);

        ItemWarehouseHistoryDTO history = MapperUtils.copy(newDTO, new ItemWarehouseHistoryDTO());
        history.setId(SnowflakeId.getInstance().nextId());
        history.setItemWarehouseId(newDTO.getId());
        history.setVersion(0L);
        history.setNew(true);
        history.setOldData(oldData);
        history.setInvTransactionId(lotTransactionDTO.getInvTransactionId());
        history.setLotTransactionId(lotTransactionDTO.getId());
        history.setQuantity(lotTransactionDTO.getQuantity());
        history.setInvHeaderId(headerDTO.getId());
        history.setType(headerDTO.getTransType());
        history.setAction(headerDTO.getTransaction());
        history.setCommand(getCommand(headerDTO.getTransaction()));
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistoryGR(InvHeaderDTO headerDTO,
                                                         ItemWarehouseDTO dto,
                                                         LotMasterDTO lotMasterDTO,
                                                         Map<Long, Long> lotWithTransactionByMap) {
        ItemWarehouseHistoryDTO history = MapperUtils.copy(dto, new ItemWarehouseHistoryDTO());
        history.setId(SnowflakeId.getInstance().nextId());
        history.setItemWarehouseId(dto.getId());
        history.setVersion(0L);
        history.setNew(true);
        history.setType(headerDTO.getTransType());
        history.setAction(headerDTO.getTransaction());
        history.setCommand(getCommand(headerDTO.getTransaction()));

        Long transactionId = lotWithTransactionByMap.get(lotMasterDTO.getId());
        history.setInvHeaderId(headerDTO.getId());
        history.setInvTransactionId(Optional.ofNullable(transactionId).orElse(lotMasterDTO.getInvTransactionId()));
        history.setQuantity(lotMasterDTO.getQuantity());
        return history;
    }

    public static ItemWarehouseHistoryDTO buildHistory(InvHeaderDTO headerDTO, LotTransactionDTO lotTransactionDTO,
                                                       ItemWarehouseDTO newDTO, ItemWarehouseDTO oldDTO) {
        Map<String, Object> oldData = buildOldData(oldDTO);

        ItemWarehouseHistoryDTO history = MapperUtils.copy(newDTO, new ItemWarehouseHistoryDTO());
        history.setId(SnowflakeId.getInstance().nextId());
        history.setItemWarehouseId(newDTO.getId());
        history.setVersion(0L);
        history.setNew(true);
        history.setOldData(oldData);
        history.setInvTransactionId(lotTransactionDTO.getInvTransactionId());
        history.setLotTransactionId(lotTransactionDTO.getId());
        history.setQuantity(lotTransactionDTO.getQuantity());
        history.setInvHeaderId(headerDTO.getId());
        history.setType(headerDTO.getTransType());
        history.setAction(headerDTO.getTransaction());
        history.setCommand(getCommand(headerDTO.getTransaction()));
        return history;
    }

    public static Map<String, Object> buildOldData(ItemWarehouseDTO dto) {
        // Sinh history truoc khi thay doi du lieu cu
        Map<String, Object> oldData = new HashMap<>();
        oldData.put("id", dto.getId());
        oldData.put("available", dto.getAvailable());
        oldData.put("onHand", dto.getOnHand());
        oldData.put("allocated", dto.getAllocated());

        return oldData;
    }

    private static String getCommand(String type) {
        return (Objects.equals(type, ApplicationConstants.TransactionType.GI.getValue())
                || Objects.equals(type, ApplicationConstants.TransactionType.ADJ_OUT.getValue()))
                ? ApplicationConstants.Command.DECREASE.name()
                : ApplicationConstants.Command.INCREASE.name();
    }

}
