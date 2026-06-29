package com.xdp.inv.model;


// import com.fasterxml.jackson.annotation.JsonFormat;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.LotPickItem;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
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
        @Index(name = "lot_transaction_idx_item_code", columnList = "companyId, itemCode"),
        @Index(name = "lot_transaction_idx_warehouse_code", columnList = "companyId, warehouseCode"),
        @Index(name = "lot_transaction_idx_site_warehouse_code", columnList = "companyId, siteCode, warehouseCode"),
        @Index(name = "lot_transaction_idx_inv_transaction_id", columnList = "companyId, invTransactionId"),
        @Index(name = "lot_transaction_idx_item_warehouse_status_code", columnList = "companyId, itemCode, warehouseCode, status"),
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

    String lotCode;

    // Hang hoa
    String itemCode;

    // Nha may
    String siteCode;

    // Kho
    String warehouseCode;

    // ID cua Vi tri trong Kho
    String locationCode;

    // Loai cua Vi tri trong Kho
    String locationType;

    String refCode;

    String refType;

    String unit;

    BigDecimal quantity;

    BigDecimal unitCost;

    // Don gia tai thoi diem
    BigDecimal unitCostAtTime;

    String transCode;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant expiredDate;

    String reason;

    String action;

    public static LotTransaction createReserve(RequestContext context, InvTransaction invTransaction, Item item, String lotCode, BigDecimal quantity, BigDecimal unitCost) {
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
                .lotCode(lotCode)
                .itemCode(invTransaction.getItemCode())
                .siteCode(invTransaction.getSiteCode())
                .warehouseCode(invTransaction.getWarehouseCode())
                .unit(item.getUnit())
                .quantity(quantity)
                .unitCost(unitCost)
                .build();
    }

    public static LotTransaction clone(RequestContext context, LotTransaction entity) {
        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(entity.getInvHeaderId())
                .transCode(entity.getTransCode())
                .action(entity.getAction())
                .invTransactionId(entity.getInvTransactionId())
                .lotCode(entity.getLotCode())
                .itemCode(entity.getItemCode())
                .siteCode(entity.getSiteCode())
                .warehouseCode(entity.getWarehouseCode())
                .locationCode(entity.getLocationCode())
                .locationType(entity.getLocationType())
                .unit(entity.getUnit())
                .quantity(entity.getQuantity())
                .unitCost(entity.getUnitCost())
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
                .lotCode(dto.getLotCode())
                .itemCode(dto.getItemCode())
                .siteCode(dto.getSiteCode())
                .warehouseCode(dto.getWarehouseCode())
                .locationCode(dto.getLocationCode())
                .locationType(dto.getLocationType())
                .unit(dto.getUnit())
                .quantity(dto.getQuantity())
                .unitCost(dto.getUnitCost())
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
                .lotCode(dto.getLotCode())
                .itemCode(dto.getItemCode())
                .siteCode(dto.getSiteCode())
                .warehouseCode(dto.getWarehouseCode())
                .locationCode(dto.getLocationCode())
                .locationType(dto.getLocationType())
                .unit(dto.getUnit())
                .quantity(dto.getQuantity())
                .unitCost(dto.getUnitCost())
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
                .itemCode(invTransaction.getItemCode())
                .siteCode(invTransaction.getSiteCode())
                .warehouseCode(invTransaction.getWarehouseCode())
                .lotCode(lotMasterDTO.getCode())
                .unit(lotMasterDTO.getUnit())
                .unitCost(lotMasterDTO.getUnitCost())
                .quantity(quantity)
                .status(ApplicationConstants.STATUS_NEW)
                .build();
    }

    public static LotTransaction build(
            RequestContext context, SoTransactionDTO dto, Item item, ItemWarehouse iw
    ) {
        return LotTransaction.builder()
                .invHeaderId(null)
                .invTransactionId(null)
                .transCode(null)
                .refCode(dto.getCode())
                .refType("SO_TRANSACTION")
                .itemCode(item != null ? item.getCode() : null)
                .siteCode(iw != null ? iw.getSiteCode() : null)
                .warehouseCode(iw != null ? iw.getWarehouseCode() : null)
                .unit(dto.getUnit())
                .quantity(BigDecimal.valueOf(dto.getQuantity()))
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
