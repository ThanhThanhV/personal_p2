package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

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
                @Index(name = "item_wh_reservation_idx_group", columnList = "companyId, itemId, warehouseId, siteId, state"),
                @Index(name = "item_wh_reservation_idx_source_header", columnList = "companyId, sourceType, sourceHeaderId"),
                @Index(name = "item_wh_reservation_idx_source_line", columnList = "companyId, sourceTransId"),
                @Index(name = "item_wh_reservation_idx_item_warehouse", columnList = "companyId, itemWarehouseId")
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
// Hang hoa trong kho giu cho
public class ItemWarehouseReservation extends PersistableEntity<Long> {

    @Id
    Long id;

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
    @Column(name = "source_type", nullable = false, length = 20)
    String sourceType;

    // ID cua header (SO header, GI header...)
    @Column(name = "source_header_id", nullable = false)
    Long sourceHeaderId;

    // DI cua line (SO line, GI line...)
    @Column(name = "source_trans_id", nullable = false)
    Long sourceTransId;

    // So luong giu cho
    @Column(nullable = false)
    Double quantity;

    // HOLD / CONFIRMED / RELEASED
    @Column(nullable = false, length = 20)
    String state;

    public static ItemWarehouseReservation of(
            RequestContext context,
            Long itemWarehouseId,
            InvTransaction invTransaction,
            Double quantity,
            String transType,
            String state
    ) {
        return ItemWarehouseReservation.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .itemWarehouseId(itemWarehouseId)
                .itemId(invTransaction.getItemId())
                .warehouseId(invTransaction.getWarehouseId())
                .siteId(invTransaction.getSiteId())
                .locationId(invTransaction.getLocationId())
                .locationType(invTransaction.getLocationType())
                .sourceType(transType)
                .sourceHeaderId(invTransaction.getId())
                .sourceTransId(invTransaction.getId())
                .quantity(quantity)
                .state(state)
                .build();
    }

    public static ItemWarehouseReservation ofGI(
            RequestContext context,
            Long itemWarehouseId,
            InvTransaction invTransaction,
            Double quantity
    ) {
        return of(
                context, itemWarehouseId, invTransaction, quantity,
                ApplicationConstants.TransactionType.GI.getValue(),
                ApplicationConstants.ReservationStatus.HOLD.name()
        );
    }

}
