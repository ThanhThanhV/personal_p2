package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
// Giao dich cua Lo, Hang hoa, Site, Warehouse
public class InvTransactionDTO extends BaseTransactionDTO {

    Long id;

    Long checkId;

    String code;

    String type;

    Long invHeaderId;

    Long lotId;

    Long itemId;

    String itemCode;

    String itemName;

    String unitBase;

    Integer shelfLife;

    String pricingMethod;

    // Loai giao dich lay tu MD transactionType lay truong Code
    String transCode;

    // Loai giao dich lay tu MD transactionType lay truong Type
    String transType;

    String transaction;

    Instant transDate;

    Long siteId;

    // Den nha may (Cho dieu chuyen)
    Long toSiteId;

    String configWarehouse;

    Long warehouseId;

    // Tai khoan ghi co
    String credit;

    // Tai khoan ghi no
    String debit;

    // He thong tai khoan
    Long coaId;

    // So ke toan
    Long sobId;

    // ID Vi tri trong kho
    Long locationId;

    // Duong dan Vi tri trong kho
    String locationPath;

    // Loai Vi tri trong kho
    String locationType;

    Double quantity;

    String unit;

    Double standardCost;

    Double unitCost;

    // Total Amount = unitCost * quantity
    BigDecimal totalAmount;

    // Gia tri chenh lech dung cho Dieu chinh
    BigDecimal adjustDiffAmount;

    // Dieu chinh Hang hoa Hoa don day sang (TK: 156)
    BigDecimal adjustInvDiffAmount;

    // Dieu chinh Gia von Hoa don day sang (TK: 632)
    BigDecimal adjustCogsDiffAmount;

    String state;

    String description;

    Integer headerStatus;

    List<InvAccountingDTO> invAccountingDTOs;

    @Builder.Default
    List<LotTransactionDTO> lotTransactions = new ArrayList<>();

    @Builder.Default
    List<LotMasterDTO> lotMasterDTOs = new ArrayList<>();

    public static BigDecimal getTotalAmount(String transaction, InvTransactionDTO dto) {
        BigDecimal quantity =
                BigDecimal.valueOf(Optional.ofNullable(dto.getQuantity()).orElse(0.0));

        BigDecimal unitCost =
                BigDecimal.valueOf(Optional.ofNullable(dto.getUnitCost()).orElse(0.0));

        BigDecimal totalAmount =
                Optional.ofNullable(dto.getTotalAmount()).orElse(BigDecimal.ZERO);

        // GR + NO_COST + unitCost = 0 → giu nguyen
        if (ApplicationConstants.TransactionType.GR.getValue().equals(transaction)
                && ApplicationConstants.PricingMethod.NO_COST.getValue().equals(dto.getPricingMethod())
                && unitCost.compareTo(BigDecimal.ZERO) == 0) {
            return totalAmount;
        }

        if (quantity.compareTo(BigDecimal.ZERO) == 0) {
            return totalAmount;
        }

        return quantity.multiply(unitCost);
    }

    public InvTransactionDTO(Long id, String code, String type, Long refId, String refCode, String refHeaderCode,
                             Long invHeaderId, Long lotId, Long itemId, String itemCode, String unitBase,
                             Integer shelfLife, String pricingMethod, String transCode, String transType, String transaction,
                             Instant transDate, Long siteId, Long toSiteId,  Long warehouseId, String credit, String debit, Long coaId, Long sobId,
                             Long locationId, String locationPath, String locationType, Double quantity, String unit,
                             Double standardCost, Double unitCost, BigDecimal totalAmount, String state, String description, Integer headerStatus,
                             Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                             String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.refId = refId;
        this.refCode = refCode;
        this.refHeaderCode = refHeaderCode;
        this.invHeaderId = invHeaderId;
        this.lotId = lotId;
        this.itemId = itemId;
        this.itemCode = itemCode;
        this.unitBase = unitBase;
        this.shelfLife = shelfLife;
        this.pricingMethod = pricingMethod;
        this.transCode = transCode;
        this.transType = transType;
        this.transaction = transaction;
        this.transDate = transDate;
        this.siteId = siteId;
        this.toSiteId = toSiteId;
        this.warehouseId = warehouseId;
        this.credit = credit;
        this.debit = debit;
        this.coaId = coaId;
        this.sobId = sobId;
        this.locationId = locationId;
        this.locationPath = locationPath;
        this.locationType = locationType;
        this.quantity = quantity;
        this.unit = unit;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.totalAmount = totalAmount;
        this.state = state;
        this.description = description;
        this.headerStatus = headerStatus;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public static InvTransactionDTO create(RequestContext context, String transaction, InvTransactionDTO dto) {
        Long id = (ObjectUtils.isNotEmpty(dto.getRefCode()) || ObjectUtils.isEmpty(dto.getId()))
                ? SnowflakeId.getInstance().nextId()
                : dto.getId();

        Instant now = context.getRequestTime();

        return InvTransactionDTO.builder()
                .id(id)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .code(dto.getCode())
                .createDate(now)
                .modifiedDate(now)
                .status(Constants.ENTITY_ACTIVE)
                .invHeaderId(dto.getInvHeaderId())
                .refId(dto.getRefId())
                .refCode(dto.getRefCode())
                .refHeaderCode(dto.getRefHeaderCode())
                .lotId(dto.getLotId())
                .itemId(dto.getItemId())
                .itemCode(dto.getItemCode())
                .siteId(dto.getSiteId())
                .toSiteId(dto.getToSiteId())
                .warehouseId(dto.getWarehouseId())
                .credit(dto.getCredit())
                .debit(dto.getDebit())
                .coaId(dto.getCoaId())
                .sobId(dto.getSobId())
                .locationId(dto.getLocationId())
                .locationPath(dto.getLocationPath())
                .locationType(dto.getLocationType())
                .quantity(dto.getQuantity())
                .unit(dto.getUnit())
                .unitCost(dto.getUnitCost())
                .totalAmount(getTotalAmount(transaction, dto))
                .adjustDiffAmount(dto.getAdjustDiffAmount())
                .state(dto.getState())
                .description(dto.getDescription())
                .isNew(true)
                .build();
    }

    public void update(RequestContext context, String transaction, InvTransactionDTO dto) {
        Instant now = context.getRequestTime();

        this.itemId = dto.getItemId();
        this.itemCode = dto.getItemCode();
        this.siteId = dto.getSiteId();
        this.toSiteId = dto.getToSiteId();
        this.warehouseId = dto.getWarehouseId();
        this.locationId = dto.getLocationId();
        this.locationPath = dto.getLocationPath();
        this.locationType = dto.getLocationType();
        this.quantity = dto.getQuantity();
        this.debit = dto.getDebit();
        this.credit = dto.getCredit();
        this.coaId = dto.getCoaId();
        this.sobId = dto.getSobId();
        this.unit = dto.getUnit();
        this.unitCost = dto.getUnitCost();
        this.totalAmount = getTotalAmount(transaction, dto);
        this.adjustDiffAmount = dto.getAdjustDiffAmount();
        this.state = dto.getState();
        this.description = dto.getDescription();
        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(now);
        this.setNew(false);
    }

}
