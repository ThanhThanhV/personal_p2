package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialInventoryState;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

/**
 * Snapshot vi tri ton hien tai cua mot serial.
 * Bang nay tra loi: "Serial hien co trong kho khong va dang nam tai vi tri nao?".
 *
 * <p>Moi serial ACTIVE chi duoc co toi da mot dong inventory. GR/ADJ-IN approve
 * tao dong; TRANSFER approve cap nhat vi tri; GI/GI-RET/ADJ-OUT approve xoa dong.
 * Khong dung bang nay lam lich su vi moi bien dong da nam trong
 * {@code serial_transaction}.</p>
 */
@Entity
@Table(name = "serial_inventory")
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class SerialInventory extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "serial_id", nullable = false)
    private Long serialId;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "lot_id")
    private Long lotId;

    @Column(name = "site_id")
    private Long siteId;

    @Column(name = "warehouse_id")
    private Long warehouseId;

    @Column(name = "location_id")
    private Long locationId;

    @Column(name = "state", nullable = false)
    private String state;

    /** Moi serial dai dien dung mot don vi nen quantity luon bang 1. */
    @Column(name = "quantity", nullable = false)
    @Builder.Default
    private BigDecimal quantity = BigDecimal.ONE;

    /** Tao ton ban dau tai vi tri cua transaction GR hoac ADJ-IN da duyet. */
    public static SerialInventory of(
            RequestContext context,
            InvTransaction transaction,
            Serial serial
    ) {
        return SerialInventory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .serialId(serial.getId())
                .itemId(serial.getItemId())
                .siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId())
                .locationId(transaction.getLocationId())
                .lotId(transaction.getLotId())
                .quantity(BigDecimal.ONE)
                .state(SerialInventoryState.AVAILABLE.getValue())
                .build();
    }

    /** Chuyen nguyen vi tri ton tu serial cu sang serial thay the. */
    public static SerialInventory replacement(
            RequestContext context,
            SerialInventory source,
            Serial replacement
    ) {
        return SerialInventory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .serialId(replacement.getId())
                .itemId(source.getItemId())
                .lotId(source.getLotId())
                .siteId(source.getSiteId())
                .warehouseId(source.getWarehouseId())
                .locationId(source.getLocationId())
                .state(SerialInventoryState.AVAILABLE.getValue())
                .quantity(BigDecimal.ONE)
                .build();
    }

    /** Khoi phuc ton tai vi tri nguon khi DOCUMENT-CANCEL mot chung tu GI. */
    public static SerialInventory of(
            RequestContext context,
            SerialTransaction history
    ) {
        return SerialInventory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .serialId(history.getSerialId())
                .itemId(history.getItemId())
                .lotId(history.getLotId())
                .siteId(history.getSiteId())
                .warehouseId(history.getWarehouseId())
                .locationId(history.getLocationId())
                .state(SerialInventoryState.AVAILABLE.getValue())
                .quantity(BigDecimal.ONE)
                .build();
    }
}
