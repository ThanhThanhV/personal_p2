package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.Optional;


@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_transaction_idx_inv_header_id", columnList = "companyId, invHeaderId"),
        @Index(name = "inv_transaction_idx_code", columnList = "companyId, code"),
        @Index(name = "inv_transaction_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "inv_transaction_idx_item_code", columnList = "companyId, itemCode"),
        @Index(name = "inv_transaction_idx_state", columnList = "companyId, state"),
        @Index(name = "inv_transaction_idx_status", columnList = "companyId, status"),
        @Index(name = "inv_transaction_idx_site_id", columnList = "companyId, siteId"),
        @Index(name = "inv_transaction_idx_inv_header_id", columnList = "companyId, invHeaderId"),
        @Index(name = "inv_transaction_idx_warehouse_id", columnList = "companyId, warehouseId"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvTransaction extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    @Column(length = 50)
    String code;

    @Column(nullable = false)
    Long invHeaderId;

    Long lotId;

    Long itemId;

    String itemCode;

    Long siteId;

    Long toSiteId;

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

    Long refId;

    String refCode;

    String refHeaderCode;

    Double quantity;

    String unit;

    Double unitCost;

    // Total amount = unitCost * quantity
    BigDecimal totalAmount;

    // Gia tri chenh lech dung cho Dieu chinh
    BigDecimal adjustDiffAmount;

    String state;

    @Column(columnDefinition = "TEXT")
    String description;

    public BigDecimal getTotalAmount() {
        double quantity = Optional.ofNullable(this.quantity).orElse(0.0);
        double unitCost = Optional.ofNullable(this.unitCost).orElse(0.0);
        return BigDecimal.valueOf(quantity * unitCost);
    }

    /*public static InvTransaction of(RequestContext context, InvTransactionDTO dto, Item item) {
        return InvTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .code(dto.getCode())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .invHeaderId(dto.getInvHeaderId())
                .itemId(dto.getItemId())
                .itemCode(item.getCode())
                .siteId(dto.getSiteId())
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
                .totalAmount(dto.getTotalAmount())
                .state(dto.getState())
                .description(dto.getDescription())
                .build();
    }*/

    /*public static InvTransaction of(RequestContext context, InvTransactionDTO dto) {
        double quantity = Optional.ofNullable(dto.getQuantity()).orElse(0.0);
        double unitCost = Optional.ofNullable(dto.getUnitCost()).orElse(0.0);
        Long id = Optional.ofNullable(dto.getId()).orElse(SnowflakeId.getInstance().nextId());
        return InvTransaction.builder()
                .id(id)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .code(dto.getCode())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .invHeaderId(dto.getInvHeaderId())
                .lotId(dto.getLotId())
                .itemId(dto.getItemId())
                .itemCode(dto.getItemCode())
                .siteId(dto.getSiteId())
                .warehouseId(dto.getWarehouseId())
                .credit(dto.getCredit())
                .debit(dto.getDebit())
                .coaId(dto.getCoaId())
                .sobId(dto.getSobId())
                .locationId(dto.getLocationId())
                .locationPath(dto.getLocationPath())
                .quantity(dto.getQuantity())
                .unit(dto.getUnit())
                .unitCost(dto.getUnitCost())
                .totalAmount(BigDecimal.valueOf(quantity * unitCost))
                .state(dto.getState())
                .description(dto.getDescription())
                .build();
    }*/

    public static InvTransaction cloneForLot(RequestContext context, InvHeader header, LotMaster lotMaster) {
        double quantity = Optional.ofNullable(lotMaster.getQuantity()).orElse(0.0);
        double unitCost = Optional.ofNullable(lotMaster.getUnitCost()).orElse(0.0);

        Long id = SnowflakeId.getInstance().nextId();
        return InvTransaction.builder()
                .id(id)
                .invHeaderId(header.getId())
                .lotId(lotMaster.getId())
                .itemId(lotMaster.getItemId())
                .itemCode(lotMaster.getItemCode())
                .siteId(lotMaster.getSiteId())
                .warehouseId(lotMaster.getWarehouseId())
                .locationId(lotMaster.getLocationId())
                .locationType(lotMaster.getLocationType())
                .quantity(quantity)
                .unit(lotMaster.getUnit())
                .unitCost(unitCost)
                .totalAmount(BigDecimal.valueOf(quantity * unitCost))
                // Info Audit
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();
    }

    public static InvTransaction ofDocumentCancel(RequestContext context, InvHeaderDTO oldHeader, InvHeader cancelHeader, InvTransactionDTO transactionDTO) {
        return InvTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(cancelHeader.getId())
                .lotId(transactionDTO.getLotId())
                .itemId(transactionDTO.getItemId())
                .itemCode(transactionDTO.getItemCode())
                .siteId(transactionDTO.getSiteId())
                .toSiteId(transactionDTO.getToSiteId())
                .warehouseId(transactionDTO.getWarehouseId())
                .credit(transactionDTO.getCredit())
                .debit(transactionDTO.getDebit())
                .coaId(transactionDTO.getCoaId())
                .sobId(transactionDTO.getSobId())
                .locationId(transactionDTO.getLocationId())
                .locationPath(transactionDTO.getLocationPath())
                .refHeaderCode(oldHeader.getCode())
                .refCode(transactionDTO.getCode())
                .refId(transactionDTO.getId())
                .locationPath(transactionDTO.getLocationPath())
                .locationPath(transactionDTO.getLocationPath())
                .quantity(transactionDTO.getQuantity())
                .unit(transactionDTO.getUnit())
                .unitCost(transactionDTO.getUnitCost())
                .totalAmount(transactionDTO.getTotalAmount())
                .state(transactionDTO.getState())
                .description(transactionDTO.getDescription())
                // Info Audit
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();
    }

    /*private static InvTransaction baseBuilder(
            RequestContext context,
            InvHeader invHeader,
            String itemCode,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalAmount,
            String code
    ) {
        return InvTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(invHeader.getId())
                .code(code)
                .itemCode(itemCode)
                .quantity(quantity.doubleValue())
                .unitCost(unitCost.doubleValue())
                .totalAmount(totalAmount)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .version(0L)
                .isNew(true)
                .build();
    }*/

    public void update(RequestContext context, InvTransactionDTO dto) {
        // this.invHeaderId = dto.getInvHeaderId();
        this.itemId = dto.getItemId();
        this.itemCode = dto.getItemCode();
        this.siteId = dto.getSiteId();
        this.toSiteId = dto.getToSiteId();
        this.warehouseId = dto.getWarehouseId();
        this.credit = dto.getCredit();
        this.debit = dto.getDebit();
        this.coaId = dto.getCoaId();
        this.sobId = dto.getSobId();
        this.locationId = dto.getLocationId();
        this.locationPath = dto.getLocationPath();
        this.locationType = dto.getLocationType();
        this.quantity = dto.getQuantity();
        this.unit = dto.getUnit();
        this.unitCost = dto.getUnitCost();
        this.totalAmount = dto.getTotalAmount();
        this.state = dto.getState();
        this.description = dto.getDescription();

        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void updateSite(RequestContext context, String transaction, Long siteId) {
        ApplicationConstants.TransactionType transactionType = ApplicationConstants.TransactionType.fromValue(transaction);
        if (transactionType == ApplicationConstants.TransactionType.GI) {
            this.quantity = null;
            this.totalAmount = null;
        }
        if (transactionType == ApplicationConstants.TransactionType.ADJ_IN
                || transactionType == ApplicationConstants.TransactionType.ADJ_OUT) {
            this.quantity = null;
            this.totalAmount = null;
            this.unitCost = null;
            this.lotId = null;
            this.refHeaderCode = null;
        }

        this.siteId = siteId;
        this.warehouseId = null;
        this.locationId = null;
        this.locationPath = null;
        this.locationType = null;

        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

}
