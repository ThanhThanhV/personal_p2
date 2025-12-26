package com.xdp.scm_inv.sdk.dto;

import com.xdp.lib.utils.MapperUtils;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Date;
import java.util.Map;
import java.util.Optional;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Lich su Hang hoa trong kho
public class ItemWarehouseHistoryDTO extends XDPBaseDTO {

    String type; // Type tu LOT (available, po, so, etc.)

    Long warehouseId;

    Long siteId;

    Long itemId;

    Long invHeaderId;

    Long invTransactionId;

    Long lotTransactionId;

    String unit;

    // Ton kho thuc te = onHand - allocated
    Double available;

    // So luong hang thuc te
    Double onHand;

    // Hang giu cho
    Double allocated;

    Map<String, Object> oldData;

    public ItemWarehouseHistoryDTO(Long id, Long warehouseId, Long siteId, Long itemId,
                                   Long invHeaderId, Long invTransactionId, Long lotTransactionId,
                                   String unit, Double available, Double onHand, Double allocated, Map<String, Object> oldData,
                                   Long companyId, Date createDate, String createBy, Date modifiedDate,
                                   String updateBy, Long version, Integer status) {
        this.id = id;
        this.warehouseId = warehouseId;
        this.siteId = siteId;
        this.itemId = itemId;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotTransactionId = lotTransactionId;
        this.unit = unit;
        this.available = available;
        this.onHand = onHand;
        this.allocated = allocated;
        this.oldData = oldData;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public static ItemWarehouseHistoryDTO buildHistory(String type, ItemWarehouseDTO dto, LotMasterDTO lotMasterDTO, Map<Long, Long> lotWithTransactionByMap) {
        ItemWarehouseHistoryDTO history = MapperUtils.copy(dto, new ItemWarehouseHistoryDTO());
        history.setType(type);
        history.setId(null);
        history.setVersion(0L);
        history.setNew(true);

        Long transactionId = lotWithTransactionByMap.get(lotMasterDTO.getId());
        history.setInvHeaderId(lotMasterDTO.getInvHeaderId());
        history.setInvTransactionId(Optional.ofNullable(transactionId).orElse(lotMasterDTO.getInvTransactionId()));
        return history;
    }

}
