package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Date;

@Entity
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "item_warehouse_reservation",
        indexes = {
                @Index(name = "item_wh_reservation_idx_ref", columnList = "companyId, refId"),
                @Index(name = "item_wh_reservation_idx_group", columnList = "companyId, itemId, warehouseId, siteId, state"),
                @Index(name = "item_wh_reservation_idx_header", columnList = "companyId, type, headerId"),
                @Index(name = "item_wh_reservation_idx_transaction", columnList = "companyId, transactionId"),
                @Index(name = "item_wh_reservation_idx_transaction_ref", columnList = "companyId, transactionId, type, state"),
                @Index(name = "item_wh_reservation_idx_item_warehouse", columnList = "companyId, itemWarehouseId")
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
// Hang hoa trong kho giu cho
public class ItemWarehouseReservation extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(name = "ref_id")
    Long refId;

    @Column(name = "item_warehouse_id", nullable = false)
    Long itemWarehouseId;

    @Column(name = "site_id", nullable = false)
    Long siteId;

    @Column(name = "warehouse_id", nullable = false)
    Long warehouseId;

    @Column(name = "location_id", nullable = false)
    Long locationId;

    @Column(name = "location_type", length = 30)
    String locationType;

    @Column(name = "item_id", nullable = false)
    Long itemId;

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

    private static ItemWarehouseReservation base(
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
            Double quantity,
            String state
    ) {
        return ItemWarehouseReservation.builder()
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
                .executedQuantity(0d)
                .remainingQuantity(quantity)
                .state(state)
                .build();
    }

    public static ItemWarehouseReservation ofGI(
            RequestContext context,
            Long itemWarehouseId,
            InvTransaction tran,
            Double quantity
    ) {
        return base(
                context,
                itemWarehouseId,
                tran.getItemId(),
                tran.getWarehouseId(),
                tran.getLocationId(),
                tran.getLocationType(),
                tran.getSiteId(),
                ApplicationConstants.ReservationType.GI.getValue(),
                tran.getInvHeaderId(),
                tran.getId(),
                quantity,
                ApplicationConstants.ReservationState.HOLD.name()
        );
    }

    public static ItemWarehouseReservation ofSO(
            RequestContext context,
            Long itemWarehouseId,
            BaseTransactionDTO dto,
            Double quantity
    ) {
        Long warehouseId = dto.getWarehouseId();
        return base(
                context,
                itemWarehouseId,
                dto.getItemId(),
                warehouseId,
                warehouseId, // SO khong co location
                ApplicationConstants.WarehouseType.WAREHOUSE.getValue(),
                dto.getSiteId(),
                ApplicationConstants.ReservationType.SO.getValue(),
                dto.getHeaderId(),
                dto.getId(),
                quantity,
                ApplicationConstants.ReservationState.HOLD.name()
        );
    }

    public static ItemWarehouseReservation ofDO(
            RequestContext context,
            ItemWarehouseReservation refReservation,
            BaseTransactionDTO dto,
            Double quantity
    ) {
        Long warehouseId = dto.getWarehouseId();
        ItemWarehouseReservation r = base(
                context,
                refReservation.getItemWarehouseId(),
                dto.getItemId(),
                warehouseId,
                warehouseId,
                ApplicationConstants.WarehouseType.WAREHOUSE.getValue(),
                dto.getSiteId(),
                ApplicationConstants.ReservationType.DO.getValue(),
                dto.getHeaderId(),
                dto.getId(),
                quantity,
                ApplicationConstants.ReservationState.HOLD.name()
        );
        r.setRefId(refReservation.getId());
        return r;
    }

    public void updateStateCanceled(RequestContext context) {
        this.setState(ApplicationConstants.ReservationState.CANCELLED.name());
        this.setStatus(ApplicationConstants.STATUS_INACTIVE);
        this.setModifiedDate(new Date());
        this.setUpdateBy(context.getRequester());
    }

}
