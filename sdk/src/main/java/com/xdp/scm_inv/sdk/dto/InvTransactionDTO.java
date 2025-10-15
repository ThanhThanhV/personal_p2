package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.Date;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Giao dich cua Lo, Hang hoa, Site, Warehouse
public class InvTransactionDTO extends XDPBaseDTO {

    Long id;

    String code;

    String type;

    Long refId;

    String refCode;

    Long invHeader;

    Long itemId;

    String itemCode;

    String unitBase;

    Integer shelfLife;

    String pricingMethod;

    String transaction;

    String transCode;

    Date transDate;

    Long fromSite;

    Long fromWarehouse;

    Long toSite;

    Long toWarehouse;

    Long lotId;

    // Vi tri trong kho (Ke)
    String location;

    Double quantity;

    String unit;

    Double standardCost;

    Double unitCost;

    // Total Amount = unitCost * quantity
    BigDecimal totalAmount;

    String state;

    Integer headerStatus;

    public InvTransactionDTO(Long id, String code, String type, Long refId, String refCode, Long invHeader,
                             Long itemId, String itemCode, String unitBase, Integer shelfLife,
                             String pricingMethod, String transaction, String transCode, Date transDate,
                             Long fromSite, Long fromWarehouse, Long toSite, Long toWarehouse, Long lotId,
                             String location, Double quantity, String unit, Double standardCost, Double unitCost, BigDecimal totalAmount,
                             String state, Integer headerStatus,
                             Long companyId, Date createDate, String createBy, Date modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.refId = refId;
        this.refCode = refCode;
        this.invHeader = invHeader;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.unitBase = unitBase;
        this.shelfLife = shelfLife;
        this.pricingMethod = pricingMethod;
        this.transaction = transaction;
        this.transCode = transCode;
        this.transDate = transDate;
        this.fromSite = fromSite;
        this.fromWarehouse = fromWarehouse;
        this.toSite = toSite;
        this.toWarehouse = toWarehouse;
        this.lotId = lotId;
        this.location = location;
        this.quantity = quantity;
        this.unit = unit;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.state = state;
        this.headerStatus = headerStatus;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
