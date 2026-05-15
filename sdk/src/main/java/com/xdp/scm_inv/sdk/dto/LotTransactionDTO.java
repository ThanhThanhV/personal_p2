package com.xdp.scm_inv.sdk.dto;

// import com.fasterxml.jackson.annotation.JsonFormat;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Giao dich cua Lo
public class LotTransactionDTO extends BaseTransactionDTO {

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

    // Nha may
    Long siteId;

    // Kho
    Long warehouseId;

    // ID cua Vi tri trong Kho
    Long locationId;

    // Loai cua Vi tri trong Kho
    String locationType;

    String refCode;

    String refType;

    String unit;

    Double quantity;

    Double unitCost;

    // Don gia tai thoi diem
    Double unitCostAtTime;

    // So tien chenh lech (Kiem ke)
    BigDecimal differentAmount;

    // So luong chenh lech (Kiem ke)
    BigDecimal differentQuantity;

    // Gia tri dieu chinh chenh lech
    BigDecimal adjustDiffAmount;

    // Dung de dieu chinh don gia
    BigDecimal totalAmount;

    String transCode;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant expiredDate;

    String reason;

    String action;

    LotTransactionTransferDTO lotTransactionTransferDTO;

    public LotTransactionDTO(Long id, Long invHeaderId, Long invTransactionId, Long lotId, String lotCode,
                             Long itemId, String itemCode, String itemName, String pricingMethod, String unitBase,
                             Long siteId, Long warehouseId, Long locationId, String locationType, String refCode, String refType, String unit,
                             Double quantity, Double standardCost, Double unitCost, Double unitCostAtTime, String transCode,
                             Instant expiredDate, String reason, String action,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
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
        this.locationId = locationId;
        this.locationType = locationType;
        this.refCode = refCode;
        this.refType = refType;
        this.unit = unit;
        this.quantity = quantity;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.unitCostAtTime = unitCostAtTime;
        this.transCode = transCode;
        this.expiredDate = expiredDate;
        this.reason = reason;
        this.action = action;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    // Co Total Amount de dieu chinh don gia
    public LotTransactionDTO(Long id, Long invHeaderId, Long invTransactionId, Long lotId, String lotCode,
                             Long itemId, String itemCode, String itemName, String pricingMethod, String unitBase,
                             Long siteId, Long warehouseId, Long locationId, String locationType, String refCode, String refType, String unit,
                             Double quantity, Double standardCost, Double unitCost, Double unitCostAtTime, String transCode,
                             Instant expiredDate, String reason, String action, BigDecimal adjustDiffAmount, BigDecimal totalAmount,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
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
        this.locationId = locationId;
        this.locationType = locationType;
        this.refCode = refCode;
        this.refType = refType;
        this.unit = unit;
        this.quantity = quantity;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.unitCostAtTime = unitCostAtTime;
        this.transCode = transCode;
        this.expiredDate = expiredDate;
        this.reason = reason;
        this.action = action;
        this.adjustDiffAmount = adjustDiffAmount;
        this.totalAmount = totalAmount;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public LotTransactionDTO(
            Long lotId,
            String unit,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Double quantity
    ) {
        this.lotId = lotId;
        this.unit = unit;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.quantity = quantity;
    }

    public LotTransactionDTO(
            Long lotId,
            Long invTransactionId,
            String unit,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Double quantity
    ) {
        this.lotId = lotId;
        this.invTransactionId = invTransactionId;
        this.unit = unit;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.quantity = quantity;
    }


    public static LotTransactionDTO create(
            RequestContext context, Long invHeaderId, String transCode, String transaction,
            InvTransactionDTO invTransaction, LotMasterDTO lotMasterDTO, Double quantity
    ) {
        boolean isAdjustTransaction =
                ApplicationConstants.TransactionType.ADJ_IN.getValue().equals(transaction)
                        || ApplicationConstants.TransactionType.ADJ_OUT.getValue().equals(transaction);

        double unitCost = isAdjustTransaction
                ? (invTransaction.getUnitCost() != null
                ? invTransaction.getUnitCost()
                : lotMasterDTO.getUnitCost())
                : lotMasterDTO.getUnitCost();

        Instant now = context.getRequestTime();

        return LotTransactionDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(now)
                .modifiedDate(now)
                .invHeaderId(invHeaderId)
                .invTransactionId(invTransaction.getId())
                .transCode(transCode)
                .itemId(invTransaction.getItemId())
                .siteId(invTransaction.getSiteId())
                .warehouseId(invTransaction.getWarehouseId())
                .locationId(lotMasterDTO.getLocationId())
                .locationType(lotMasterDTO.getLocationType())
                .lotId(lotMasterDTO.getId())
                .unit(lotMasterDTO.getUnit())
                .unitCost(unitCost)
                .unitCostAtTime(unitCost)
                .quantity(quantity)
                .status(Constants.ENTITY_DRAFT)
                .isNew(true)
                .build();
    }

    public void updateTotalAmount() {
        Double quantity = Optional.ofNullable(this.getQuantity()).orElse(0.0);
        Double unitCost = Optional.ofNullable(this.getUnitCost()).orElse(0.0);
        this.setTotalAmount(BigDecimal.valueOf(quantity * unitCost));
    }

    public String buildKeyItemSite(boolean isCompany, LotTransactionDTO dto) {
        // Group by unit + itemId + siteId
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

    public String buildKeyLotTransaction(LotTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getUnitBase(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

}
