package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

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

    Long invHeaderId;

    Long lotId;

    Long itemId;

    String itemCode;

    String unitBase;

    Integer shelfLife;

    String pricingMethod;

    String transaction;

    String transCode;

    Date transDate;

    Long siteId;

    Long warehouseId;

    // Long fromSite;

    // Long fromWarehouse;

    // Long toSite;

    // Long toWarehouse;

    // Khu vuc trong kho
    String zone;

    String zoneName;

    // Ke trong kho
    String shelf;

    String shelfName;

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

    List<InvAccountingDTO> invAccountingDTOs;

    public InvTransactionDTO(Long id, String code, String type, Long refId, String refCode, Long invHeaderId, Long lotId,
                             Long itemId, String itemCode, String unitBase, Integer shelfLife, String pricingMethod,
                             String transaction, String transCode, Date transDate, Long siteId, Long warehouseId,
                             String zone, String shelf, String location, Double quantity, String unit,
                             Double standardCost, Double unitCost, BigDecimal totalAmount,
                             String state, Integer headerStatus,
                             Long companyId, Date createDate, String createBy, Date modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.refId = refId;
        this.refCode = refCode;
        this.invHeaderId = invHeaderId;
        this.lotId = lotId;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.unitBase = unitBase;
        this.shelfLife = shelfLife;
        this.pricingMethod = pricingMethod;
        this.transaction = transaction;
        this.transCode = transCode;
        this.transDate = transDate;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.zone = zone;
        this.shelf = shelf;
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
