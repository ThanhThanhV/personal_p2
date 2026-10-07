package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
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
                @Index(name = "item_wh_allocation_idx_group_id", columnList = "companyId, itemId, warehouseId, siteId, state"),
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

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    Long locationId;

    @Column(name = "location_type", length = 30)
    String locationType;

    @Column(nullable = false)
    Long itemId;

    /**
     * Lô nguồn được giữ cho nghiệp vụ có quản lý lot, hiện dùng cho REQ-TRANSFER/TRANSFER.
     * REQ-GI cũ có thể để trống vì allocation được tách theo tồn kho và picking.
     */
    Long lotId;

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
    @Column(name = "reserved_quantity", nullable = false, precision = 38, scale = 6)
    BigDecimal reservedQuantity;

    // So luong da su dung
    @Column(name = "executed_quantity", nullable = false, precision = 38, scale = 6)
    @Builder.Default
    BigDecimal executedQuantity = BigDecimal.ZERO;

    // So luong con lai
    @Column(name = "remaining_quantity", nullable = false, precision = 38, scale = 6)
    BigDecimal remainingQuantity;

    // HOLD / CONFIRMED / RELEASED
    @Column(nullable = false, length = 20)
    String state;

    private static ItemWarehouseAllocation base(
            RequestContext context,
            Long itemWarehouseId,
            Long itemId,
            Long warehouseId,
            Long locationId,
            String locationType,
            Long siteId,
            String type,
            Long headerId,
            Long transactionId,
            BigDecimal quantity,
            String state
    ) {
        return ItemWarehouseAllocation.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .itemWarehouseId(itemWarehouseId)
                .itemId(itemId)
                .warehouseId(warehouseId)
                .locationId(locationId)
                .locationType(locationType)
                .siteId(siteId)
                .type(type)
                .headerId(headerId)
                .transactionId(transactionId)
                .reservedQuantity(quantity)
                .executedQuantity(BigDecimal.ZERO)
                .remainingQuantity(quantity)
                .state(state)
                .build();
    }

    public static ItemWarehouseAllocation ofGI(
            RequestContext context,
            Long itemWarehouseId,
            InvTransaction tran,
            BigDecimal quantity
    ) {
        return base(
                context,
                itemWarehouseId,
                tran.getItemId(),
                tran.getWarehouseId(),
                tran.getLocationId(),
                tran.getLocationType(),
                tran.getSiteId(),
                ApplicationConstants.AllocationType.GI.getValue(),
                tran.getInvHeaderId(),
                tran.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
    }

    public static ItemWarehouseAllocation ofRequestGI(
            RequestContext context,
            ItemWarehouse stock,
            WmsRequestLine line,
            BigDecimal quantity
    ) {
        return base(
                context,
                stock.getId(),
                line.getItemId(),
                line.getWarehouseId(),
                stock.getLocationId(),
                stock.getLocationType(),
                line.getSiteId(),
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                line.getHeaderId(),
                line.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
    }

    /** Giữ tồn nguồn cho một dòng yêu cầu điều chuyển. */
    public static ItemWarehouseAllocation ofRequestTransfer(
            RequestContext context,
            ItemWarehouse stock,
            WmsRequestLine line,
            BigDecimal quantity
    ) {
        ItemWarehouseAllocation allocation = base(
                context,
                stock.getId(),
                line.getItemId(),
                line.getWarehouseId(),
                line.getLocationId(),
                stock.getLocationType(),
                line.getSiteId(),
                ApplicationConstants.AllocationType.REQ_TRANSFER.getValue(),
                line.getHeaderId(),
                line.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
        allocation.setLotId(line.getLotId());
        return allocation;
    }

    /** Chuyển quyền giữ từ REQ-TRANSFER sang vế nguồn của chứng từ TRANSFER V2. */
    public static ItemWarehouseAllocation ofTransfer(
            RequestContext context,
            ItemWarehouseAllocation parent,
            InvHeader header,
            LotTransaction source,
            BigDecimal quantity
    ) {
        ItemWarehouseAllocation allocation = base(
                context,
                parent.getItemWarehouseId(),
                source.getItemId(),
                source.getWarehouseId(),
                source.getLocationId(),
                source.getLocationType(),
                source.getSiteId(),
                ApplicationConstants.AllocationType.TRANSFER.getValue(),
                header.getId(),
                source.getId(),
                quantity,
                ApplicationConstants.AllocationState.HOLD.name()
        );
        allocation.setLotId(source.getLotId());
        allocation.setRefId(parent.getId());
        return allocation;
    }

    public static ItemWarehouseAllocation ofSO(
            RequestContext context,
            ItemWarehouse itemWarehouse,
            BaseTransactionDTO dto,
            BigDecimal quantity
    ) {
        return base(
                context,
                itemWarehouse.getId(),
                dto.getItemId(),
                dto.getWarehouseId(),
                dto.getLocationId(),
                ApplicationConstants.WarehouseType.WAREHOUSE.getValue(),
                dto.getSiteId(),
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
            BigDecimal quantity
    ) {
        Long warehouseId = refAllocation.getWarehouseId();
        ItemWarehouseAllocation r = base(
                context,
                refAllocation.getItemWarehouseId(),
                dto.getItemId(),
                warehouseId,
                refAllocation.getLocationId(),
                ApplicationConstants.WarehouseType.WAREHOUSE.getValue(),
                refAllocation.getSiteId(),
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
