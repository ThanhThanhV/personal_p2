package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.LotPickItem;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_so.sdk.dto.SoTransactionDTO;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "lot_transaction_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "lot_transaction_idx_warehouse_id", columnList = "companyId, warehouseId"),
        @Index(name = "lot_transaction_idx_site_warehouse_id", columnList = "companyId, siteId, warehouseId"),
        @Index(name = "lot_transaction_idx_inv_transaction_id", columnList = "companyId, invTransactionId"),
        @Index(name = "lot_transaction_idx_standard_layer", columnList = "companyId, lotId, createDate"),
        @Index(name = "lot_transaction_idx_item_warehouse_status_id", columnList = "companyId, itemId, warehouseId, status"),
        @Index(name = "lot_transaction_idx_pick_status", columnList = "companyId, status"),
        @Index(name = "lot_transaction_idx_pick_expired", columnList = "companyId, expiredDate"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransaction extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    Long invHeaderId;

    Long invTransactionId;

    Long lotId;

    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    Long locationId;

    // Loai cua Vi tri trong Kho
    String locationType;

    @Column(name = "ref_header_code", length = 50)
    String refHeaderCode;

    Long refId;

    String refCode;

    String refType;

    String unit;

    @Column(precision = 38, scale = 6)
    BigDecimal quantity;

    /** Giá xuất của lớp lô; với MANUAL_SPECIFIC_COST đây là giá người dùng nhập. */
    @Column(precision = 38, scale = 6)
    BigDecimal unitCost;

    /** Giá tiêu chuẩn của lớp giá nhập; không thay đổi khi Item đổi giá chuẩn. */
    @Column(precision = 38, scale = 6)
    BigDecimal standardCost;

    /** Giá gốc của lô tại thời điểm xuất, dùng giảm giá trị tồn kho. */
    @Column(precision = 38, scale = 6)
    BigDecimal unitCostAtTime;

    String transCode;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant expiredDate;

    String reason;

    String action;

    String credit;

    String debit;

    /**
     * Tạo giao dịch lô theo kết quả picking thực tế để GI sử dụng đúng lô và vị trí đã quét.
     */
    public static LotTransaction fromPicking(
            RequestContext context,
            InvHeader header,
            InvTransaction transaction,
            LotMaster lot,
            WarehouseLocation location,
            BigDecimal quantity
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();

        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .invHeaderId(header.getId())
                .invTransactionId(transaction.getId())
                .lotId(lot.getId())
                .itemId(transaction.getItemId())
                .siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId())
                .locationId(location.getId())
                .locationType(location.getType())
                .refHeaderCode(transaction.getRefHeaderCode())
                .refId(transaction.getRefId())
                .refCode(transaction.getRefCode())
                .unit(transaction.getUnit())
                .quantity(quantity)
                .unitCost(lot.getUnitCost())
                .transCode(header.getTransCode())
                .action(header.getTransaction())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(now)
                .modifiedDate(now)
                .build();
    }

    /** Tạo một vế nguồn hoặc đích của lịch sử điều chuyển vị trí. */
    public static LotTransaction locationTransfer(
            RequestContext context,
            InvHeader header,
            InvTransaction transaction,
            Long locationId,
            Long lotId,
            String refType
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .invHeaderId(header.getId())
                .invTransactionId(transaction.getId())
                .itemId(transaction.getItemId())
                .siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId())
                .locationId(locationId)
                .lotId(lotId)
                .refType(refType)
                .quantity(transaction.getQuantity())
                .unit(transaction.getUnit())
                .action(ApplicationConstants.LotAction.TRANSFER.name())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .build();
    }

    @PrePersist
    @PreUpdate
    void validateRequiredReferences() {
        if (itemId == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
        }
        if (siteId == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_transaction_not_blank_site_code);
        }
        if (warehouseId == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_transaction_not_blank_warehouse_code);
        }
    }

    public static LotTransaction createReserve(RequestContext context, InvTransaction invTransaction, Item item, Long lotId, BigDecimal quantity, BigDecimal unitCost) {
        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_NEW)
                .invHeaderId(invTransaction.getInvHeaderId())
                .invTransactionId(invTransaction.getId())
                .lotId(lotId)
                .itemId(invTransaction.getItemId())
                .siteId(invTransaction.getSiteId())
                .warehouseId(invTransaction.getWarehouseId())
                .locationId(invTransaction.getLocationId())
                .unit(item.getUnit())
                .quantity(quantity)
                .unitCost(unitCost)
                .standardCost(invTransaction.getStandardCost())
                .build();
    }

    public static LotTransaction clone(RequestContext context, LotTransaction entity) {
        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(entity.getInvHeaderId())
                .transCode(entity.getTransCode())
                .action(entity.getAction())
                .invTransactionId(entity.getInvTransactionId())
                .lotId(entity.getLotId())
                .itemId(entity.getItemId())
                .siteId(entity.getSiteId())
                .warehouseId(entity.getWarehouseId())
                .locationId(entity.getLocationId())
                .locationType(entity.getLocationType())
                .unit(entity.getUnit())
                .quantity(entity.getQuantity())
                .unitCost(entity.getUnitCost())
                .credit(entity.getCredit())
                .debit(entity.getDebit())
                .standardCost(entity.getStandardCost())
                .unitCostAtTime(entity.getUnitCostAtTime())
                .status(ApplicationConstants.STATUS_NEW)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .build();
    }

    public static LotTransaction create(RequestContext context, InvHeader invHeader, LotTransactionDTO dto) {
        return LotTransaction.builder()
                .id(Optional.ofNullable(dto.getId()).orElse(SnowflakeId.getInstance().nextId()))
                .invHeaderId(invHeader.getId())
                .transCode(invHeader.getTransCode())
                .action(invHeader.getTransaction())
                .invTransactionId(Optional.ofNullable(dto.getInvTransactionId()).orElse(0L))
                .lotId(dto.getLotId())
                .itemId(dto.getItemId())
                .siteId(dto.getSiteId())
                .warehouseId(dto.getWarehouseId())
                .locationId(dto.getLocationId())
                .locationType(dto.getLocationType())
                .refHeaderCode(dto.getRefHeaderCode())
                .refId(dto.getRefId())
                .refCode(dto.getRefCode())
                .refType(dto.getRefType())
                .unit(dto.getUnit())
                .quantity(dto.getQuantity())
                .unitCost(dto.getUnitCost())
                .credit(dto.getCredit())
                .debit(dto.getDebit())
                .standardCost(dto.getStandardCost())
                .unitCostAtTime(dto.getUnitCostAtTime())
                .status(ApplicationConstants.STATUS_NEW)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .build();
    }

    public static LotTransaction ofDocumentCancel(RequestContext context, InvHeader header, InvTransaction invTransaction, LotTransactionDTO dto) {
        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(header.getId())
                .transCode(header.getTransCode())
                .action(header.getTransaction())
                .invTransactionId(invTransaction.getId())
                .lotId(dto.getLotId())
                .itemId(dto.getItemId())
                .siteId(dto.getSiteId())
                .warehouseId(dto.getWarehouseId())
                .locationId(dto.getLocationId())
                .locationType(dto.getLocationType())
                .unit(dto.getUnit())
                .quantity(dto.getQuantity())
                .unitCost(dto.getUnitCost())
                .credit(dto.getCredit())
                .debit(dto.getDebit())
                .standardCost(dto.getStandardCost())
                .unitCostAtTime(dto.getUnitCostAtTime())
                // Info Audit
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_NEW)
                .build();
    }

    public static LotTransaction build(
            RequestContext context, InvHeader invHeader,
            InvTransaction invTransaction, LotMasterDTO lotMasterDTO, BigDecimal quantity
    ) {
        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .invHeaderId(invHeader.getId())
                .invTransactionId(invTransaction.getId())
                .transCode(invHeader.getTransCode())
                .itemId(invTransaction.getItemId())
                .siteId(invTransaction.getSiteId())
                .warehouseId(invTransaction.getWarehouseId())
                .locationId(invTransaction.getLocationId())
                .lotId(lotMasterDTO.getId())
                .unit(lotMasterDTO.getUnit())
                .unitCost(lotMasterDTO.getUnitCost())
                .standardCost(invTransaction.getStandardCost())
                .unitCostAtTime(lotMasterDTO.getUnitCost())
                .quantity(quantity)
                .status(ApplicationConstants.STATUS_NEW)
                .build();
    }

    public static LotTransaction build(
            RequestContext context, SoTransactionDTO dto, ItemDTO itemDTO, ItemWarehouse iw
    ) {
        return LotTransaction.builder()
                .invHeaderId(null)
                .invTransactionId(null)
                .transCode(null)
                .refCode(dto.getCode())
                .refType("SO_TRANSACTION")
                .itemId(itemDTO != null ? itemDTO.getId() : null)
                .siteId(iw != null ? iw.getSiteId() : null)
                .warehouseId(iw != null ? iw.getWarehouseId() : null)
                .locationId(iw != null ? iw.getLocationId() : null)
                .unit(dto.getUnit())
                .quantity(dto.getQuantity())
                .unitCost(dto.getUnitCost())
                .status(ApplicationConstants.STATUS_REQUEST)
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .build();
    }

    public void update(RequestContext context, LotPickItem item) {
        setQuantity(item.getPick());
        setUnit(item.getUnit());
        setUnitCost(item.getUnitCost());
        setExpiredDate(item.getExpiredDate());
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
    }

    /**
     * Cập nhật trạng thái PICK
     */
    public void updateStatus(Integer status, String reason) {
        setStatus(status);
        if (ApplicationConstants.STATUS_CANCELLED.equals(status)) {
            this.reason = reason;
        }
    }

    /**
     * Phê duyệt PICK - trừ thực tế
     */
    public void approve() {
        this.setStatus(ApplicationConstants.STATUS_APPROVED);
    }

}
