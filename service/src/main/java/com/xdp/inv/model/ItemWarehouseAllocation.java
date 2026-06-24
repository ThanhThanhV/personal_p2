package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Entity
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "item_warehouse_allocation",
        indexes = {
                @Index(name = "item_wh_allocation_idx_ref", columnList = "companyId, refId"),
                @Index(name = "item_wh_allocation_idx_group_code", columnList = "companyId, itemCode, warehouseCode, siteCode, state"),
                @Index(name = "item_wh_allocation_idx_header", columnList = "companyId, type, headerId"),
                @Index(name = "item_wh_allocation_idx_transaction", columnList = "companyId, transactionId"),
                @Index(name = "item_wh_allocation_idx_transaction_ref", columnList = "companyId, transactionId, type, state"),
                @Index(name = "item_wh_allocation_idx_item_warehouse", columnList = "companyId, itemWarehouseId")
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
// Hang hoa trong kho giu cho
public class ItemWarehouseAllocation extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    @Column(name = "ref_id")
    Long refId;

    @Column(name = "item_warehouse_id")
    Long itemWarehouseId;

    @Deprecated
    @Column(name = "site_id", nullable = false)
    Long siteId;

    String siteCode;

    @Deprecated
    @Column(name = "warehouse_id", nullable = false)
    Long warehouseId;

    String warehouseCode;

    @Deprecated
    @Column(name = "location_id", nullable = false)
    Long locationId;

    String locationCode;

    @Column(name = "location_type", length = 30)
    String locationType;

    @Deprecated
    @Column(name = "item_id", nullable = false)
    Long itemId;

    String itemCode;

    // SO / GI / TRANSFER ...
    @Column(name = "type", nullable = false, length = 20)
    String type;

    // ID cua header (SO header, GI header...)
    @Column(name = "header_id", nullable = false)
    Long headerId;

    // DI cua line (SO line, GI line...)
    @Column(name = "transaction_id", nullable = false)
    Long transactionId;

    // So luong giu ban dau
    @Column(name = "reserved_quantity", nullable = false)
    Double reservedQuantity;

    // So luong da su dung
    @Column(name = "executed_quantity", nullable = false)
    @Builder.Default
    Double executedQuantity = 0d;

    // So luong con lai
    @Column(name = "remaining_quantity", nullable = false)
    Double remainingQuantity;

    // HOLD / CONFIRMED / RELEASED
    @Column(nullable = false, length = 20)
    String state;

    private static ItemWarehouseAllocation base(
            RequestContext context,
            Long itemWarehouseId,
            Long itemId,
            String itemCode,
            Long warehouseId,
            String warehouseCode,
            Long locationId,
            String locationCode,
            String locationType,
            Long siteId,
            String siteCode,
            String type,
            Long headerId,
            Long transactionId,
            Double quantity,
            String state
    ) {
        return ItemWarehouseAllocation.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .itemWarehouseId(itemWarehouseId)
                .itemId(itemId)
                .itemCode(itemCode)
                .warehouseId(warehouseId)
                .warehouseCode(warehouseCode)
                .locationId(locationId)
                .locationCode(locationCode)
                .locationType(locationType)
                .siteId(siteId)
                .siteCode(siteCode)
                .type(type)
                .headerId(headerId)
                .transactionId(transactionId)
                .reservedQuantity(quantity)
                .executedQuantity(0d)
                .remainingQuantity(quantity)
                .state(state)
                .build();
    }

    public static ItemWarehouseAllocation ofGI(
            RequestContext context,
            Long itemWarehouseId,
            InvTransaction tran,
            Double quantity
    ) {
        return base(
                context,
                itemWarehouseId,
                tran.getItemId(),
                tran.getItemCode(),
                tran.getWarehouseId(),
                tran.getWarehouseCode(),
                tran.getLocationId(),
                tran.getLocationCode(),
                tran.getLocationType(),
                tran.getSiteId(),
                tran.getSiteCode(),
                ApplicationConstants.AllocationType.GI.getValue(),
                tran.getInvHeaderId(),
                tran.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
    }

    public static ItemWarehouseAllocation ofSO(
            RequestContext context,
            Long itemWarehouseId,
            BaseTransactionDTO dto,
            Double quantity
    ) {
        Long warehouseId = dto.getWarehouseId();
        String warehouseCode = dto.getWarehouseCode();
        return base(
                context,
                itemWarehouseId,
                dto.getItemId(),
                dto.getItemCode(),
                warehouseId,
                warehouseCode,
                warehouseId, // SO khong co location
                warehouseCode,
                ApplicationConstants.WarehouseType.WAREHOUSE.getValue(),
                dto.getSiteId(),
                dto.getSiteCode(),
                ApplicationConstants.AllocationType.SO.getValue(),
                dto.getHeaderId(),
                dto.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
    }

    public static ItemWarehouseAllocation ofDO(
            RequestContext context,
            ItemWarehouseAllocation refAllocation,
            BaseTransactionDTO dto,
            Double quantity
    ) {
        Long warehouseId = dto.getWarehouseId();
        String warehouseCode = dto.getWarehouseCode();
        ItemWarehouseAllocation r = base(
                context,
                refAllocation.getItemWarehouseId(),
                dto.getItemId(),
                dto.getItemCode(),
                warehouseId,
                warehouseCode,
                warehouseId,
                warehouseCode,
                ApplicationConstants.WarehouseType.WAREHOUSE.getValue(),
                dto.getSiteId(),
                dto.getSiteCode(),
                ApplicationConstants.AllocationType.DO.getValue(),
                dto.getHeaderId(),
                dto.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
        r.setRefId(refAllocation.getId());
        return r;
    }

    public void updateStateCanceled(RequestContext context) {
        this.setState(ApplicationConstants.AllocationState.CANCELLED.name());
        this.setStatus(ApplicationConstants.STATUS_INACTIVE);
        this.setModifiedDate(Instant.now());
        this.setUpdateBy(context.getRequester());
    }

}
