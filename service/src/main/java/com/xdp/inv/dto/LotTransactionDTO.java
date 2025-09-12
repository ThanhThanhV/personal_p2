package com.xdp.inv.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.Date;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Giao dich cua Lo
public class LotTransactionDTO extends XDPBaseDTO {

    Long invHeader;

    Long invTransactionId;

    Long lotId;

    Long itemId;

    Long siteId;

    Long warehouseId;

    Double quantity;

    Double unitCost;

    String transCode;

    Date expiredDate;

    String reason;

    String action;

    public LotTransactionDTO(Long id, Long invHeader, Long invTransactionId, Long lotId, Long itemId, Long siteId,
                             Long warehouseId, Double quantity, Double unitCost, String transCode,
                             Date expiredDate, String reason, String action,
                             Long companyId, Date createDate, String createBy, Date modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.invHeader = invHeader;
        this.invTransactionId = invTransactionId;
        this.lotId = lotId;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.quantity = quantity;
        this.unitCost = unitCost;
        this.transCode = transCode;
        this.expiredDate = expiredDate;
        this.reason = reason;
        this.action = action;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
