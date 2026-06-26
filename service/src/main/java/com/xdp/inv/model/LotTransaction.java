package com.xdp.inv.model;


// import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.request.LotPickItem;
import com.xdp.lib.annotation.IdSnowflake;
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

    @Deprecated
    Long lotId;
    String lotCode;

    // Hang hoa
    @Deprecated
    Long itemId;
    String itemCode;

    // Nha may
    @Deprecated
    Long siteId;
    String siteCode;

    // Kho
    @Deprecated
    Long warehouseId;
    String warehouseCode;

    // ID cua Vi tri trong Kho
    @Deprecated
    Long locationId;
    String locationCode;

    // Loai cua Vi tri trong Kho
    String locationType;

    String refCode;

    String refType;

    String unit;

    Double quantity;

    Double unitCost;

    // Don gia tai thoi diem
    Double unitCostAtTime;

    String transCode;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant expiredDate;

    String reason;

    String action;

    /*public static List<LotTransaction> createReserve(RequestContext context, LotPickRequest request) {
        List<LotTransaction> actions = new ArrayList<>();
        request.getPickItems().forEach(item -> {
            if (item.getQuantity() > 0) {
                actions.add(createReserve(context, request, item));
            }
        });
        return actions;
    }*/

    public static LotTransaction createReserve(RequestContext context, InvTransaction invTransaction, Item item, Long lotId, String lotCode, Double quantity, Double unitCost) {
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
                .lotCode(lotCode)
                .itemId(invTransaction.getItemId())
                .itemCode(invTransaction.getItemCode())
                .siteId(invTransaction.getSiteId())
                .siteCode(invTransaction.getSiteCode())
                .warehouseId(invTransaction.getWarehouseId())
                .warehouseCode(invTransaction.getWarehouseCode())
                .unit(item.getUnit())
                .quantity(quantity)
                .unitCost(unitCost)
                .build();
    }

    /*public static LotTransaction createReserve(RequestContext context, LotPickRequest request, LotPickItem item) {
        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .invHeaderId(request.getInvHeaderId())
                .invTransactionId(request.getTransactionId())
                .itemId(request.getItemId())
                .siteId(request.getSiteId())
                .status(ApplicationConstants.STATUS_NEW)
                .warehouseId(request.getWarehouseId())
                .lotId(item.getLotId())
                .unit(item.getUnit())
                .quantity(item.getQuantity())
                .unitCost(item.getUnitCost())
                .expiredDate(request.getPickExpiredDate())
                .transCode(request.getTransCode())
                .build();
    }*/

    public static LotTransaction clone(RequestContext context, LotTransaction entity) {
        return LotTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(entity.getInvHeaderId())
                .transCode(entity.getTransCode())
                .action(entity.getAction())
                .invTransactionId(entity.getInvTransactionId())
                .lotId(entity.getLotId())
                .lotCode(entity.getLotCode())
                .itemId(entity.getItemId())
                .itemCode(entity.getItemCode())
                .siteId(entity.getSiteId())
                .siteCode(entity.getSiteCode())
                .warehouseId(entity.getWarehouseId())
                .warehouseCode(entity.getWarehouseCode())
                .locationId(entity.getLocationId())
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
                .lotId(dto.getLotId())
                .lotCode(dto.getLotCode())
                .itemId(dto.getItemId())
                .itemCode(dto.getItemCode())
                .siteId(dto.getSiteId())
                .siteCode(dto.getSiteCode())
                .warehouseId(dto.getWarehouseId())
                .warehouseCode(dto.getWarehouseCode())
                .locationId(dto.getLocationId())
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
                .lotId(dto.getLotId())
                .lotCode(dto.getLotCode())
                .itemId(dto.getItemId())
                .itemCode(dto.getItemCode())
                .siteId(dto.getSiteId())
                .siteCode(dto.getSiteCode())
                .warehouseId(dto.getWarehouseId())
                .warehouseCode(dto.getWarehouseCode())
                .locationId(dto.getLocationId())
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
            InvTransaction invTransaction, LotMasterDTO lotMasterDTO, Double quantity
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
                .itemCode(invTransaction.getItemCode())
                .siteId(invTransaction.getSiteId())
                .siteCode(invTransaction.getSiteCode())
                .warehouseId(invTransaction.getWarehouseId())
                .warehouseCode(invTransaction.getWarehouseCode())
                .lotId(lotMasterDTO.getId())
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
                .lotId(null)
                .refCode(dto.getCode())
                .refType("SO_TRANSACTION")
                .itemId(dto.getItemId())
                .itemCode(item != null ? item.getCode() : null)
                .siteId(dto.getSiteId())
                .siteCode(iw != null ? iw.getSiteCode() : null)
                .warehouseId(dto.getWarehouseId())
                .warehouseCode(iw != null ? iw.getWarehouseCode() : null)
                .unit(dto.getUnit())
                .quantity(dto.getQuantity())
                .unitCost(dto.getUnitCost().doubleValue())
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
