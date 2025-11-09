package com.xdp.scm_inv.sdk.dto;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.utils.ApplicationConstants;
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
// Giao dich cua Lo
public class LotTransactionDTO extends XDPBaseDTO {

    Long checkId;

    Long invHeaderId;

    Long invTransactionId;

    Long invAuditDetailId;

    // Thon tin Lo
    Long lotId;
    String lotCode;

    // Thong tin Hang hoa
    Long itemId;
    String itemCode;
    String itemName;
    String pricingMethod;
    String unitBase;
    Double standardCost;

    Long siteId;

    Long warehouseId;

    String refCode;

    String refType;

    String unit;

    Double quantity;

    Double unitCost;

    // So tien chenh lech
    BigDecimal differentAmount;

    // So luong chenh lech
    BigDecimal differentQuantity;

    String transCode;

    Date expiredDate;

    String reason;

    String action;

    LotTransactionTransferDTO lotTransactionTransferDTO;

    public LotTransactionDTO(Long id, Long invHeaderId, Long invTransactionId, Long lotId, String lotCode,
                             Long itemId, String itemCode, String itemName, String pricingMethod, String unitBase,
                             Long siteId, Long warehouseId, String refCode, String refType, String unit,
                             Double quantity, Double standardCost, Double unitCost, String transCode,
                             Date expiredDate, String reason, String action,
                             Long companyId, Date createDate, String createBy, Date modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.invHeaderId = invHeaderId;
        this.invTransactionId = invTransactionId;
        this.lotId = lotId;
        this.lotCode = lotCode;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.itemName = itemName;
        this.pricingMethod = pricingMethod;
        this.unitBase = unitBase;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.refCode = refCode;
        this.refType = refType;
        this.unit = unit;
        this.quantity = quantity;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.transCode = transCode;
        this.expiredDate = expiredDate;
        this.reason = reason;
        this.action = action;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    /*public LotTransactionDTO(Long id, Long invHeader, Long invTransactionId, Long lotId, Long itemId, Long siteId,
                             Long warehouseId, String refCode, String refType, String unit, Double quantity, Double unitCost, String transCode,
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
        this.refCode = refCode;
        this.refType = refType;
        this.unit = unit;
        this.quantity = quantity;
        this.unitCost = unitCost;
        this.transCode = transCode;
        this.expiredDate = expiredDate;
        this.reason = reason;
        this.action = action;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }*/

    public static LotTransactionDTO create(
            RequestContext context, Long invHeaderId, String transCode,
            InvTransactionDTO invTransactionDTO, LotMasterDTO lotMasterDTO, Double quantity
    ) {
        return LotTransactionDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .invHeaderId(invHeaderId)
                .invTransactionId(invTransactionDTO.getId())
                .transCode(transCode)
                .itemId(invTransactionDTO.getItemId())
                .siteId(invTransactionDTO.getSiteId())
                .warehouseId(invTransactionDTO.getWarehouseId())
                .lotId(lotMasterDTO.getId())
                .unit(lotMasterDTO.getUnit())
                .unitCost(lotMasterDTO.getUnitCost())
                .quantity(quantity)
                .status(Constants.ENTITY_ACTIVE)
                .isNew(true)
                .build();
    }

}
