package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

/**
 * Giao dich vong doi cua mot serial theo chung tu kho.
 * Bang nay tra loi: "Serial dang bi chung tu nao giu va da di qua cac chung tu nao?".
 *
 * <p>Bang {@code serial_transaction} co hai vai tro theo state:</p>
 * <ul>
 *     <li>DRAFT: reservation tam thoi, giu serial cho chung tu chua duyet.</li>
 *     <li>ACTIVE: lich su bien dong da hoan tat cua serial.</li>
 * </ul>
 *
 * <p>Vi du GI quantity=2 tao hai dong DRAFT de giu hai serial. Khi approve,
 * inventory cua hai serial bi xoa va hai dong giao dich duoc ghi ACTIVE.
 * Moi dong luon dai dien cho dung mot serial va co quantity=1.</p>
 */
@Entity
@Table(name = "serial_transaction")
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class SerialTransaction extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "header_id")
    private Long headerId;

    @Column(name = "transaction_id")
    private Long transactionId;

    @Column(name = "serial_id")
    private Long serialId;

    @Column(name = "quantity")
    @Builder.Default
    private BigDecimal quantity = BigDecimal.ONE;

    @Column(name = "site_id")
    private Long siteId;

    @Column(name = "warehouse_id")
    private Long warehouseId;

    @Column(name = "location_id")
    private Long locationId;

    @Column(name = "lot_id")
    private Long lotId;

    /** DRAFT la reservation tam thoi; ACTIVE la lich su giao dich da hoan tat. */
    @Column(name = "state")
    private String state;

    // Cac truong nguon nam o site/warehouse/location/lot phia tren.
    // Cac truong dich duoi day chi co gia tri voi giao dich TRANSFER.
    @Column(name = "to_site_id")
    private Long toSiteId;

    @Column(name = "to_warehouse_id")
    private Long toWarehouseId;

    @Column(name = "to_location_id")
    private Long toLocationId;

    @Column(name = "to_lot_id")
    private Long toLotId;

    /** Tao giao dich GR/ADJ-IN tu serial master dang duoc gan vao chung tu. */
    public static SerialTransaction of(
            InvTransaction transaction,
            Serial serial,
            String state
    ) {
        return SerialTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(serial.getCompanyId())
                .headerId(transaction.getInvHeaderId())
                .transactionId(transaction.getId())
                .itemId(transaction.getItemId())
                .serialId(serial.getId())
                .quantity(BigDecimal.ONE)
                .siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId())
                .locationId(transaction.getLocationId())
                .lotId(transaction.getLotId())
                .state(state)
                .build();
    }

    /** Tao reservation GI/GI-RET/ADJ-OUT tu vi tri ton hien tai cua serial. */
    public static SerialTransaction of(
            InvTransaction transaction,
            SerialInventory inventory,
            String state
    ) {
        return SerialTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(transaction.getCompanyId())
                .headerId(transaction.getInvHeaderId())
                .transactionId(transaction.getId())
                .itemId(transaction.getItemId())
                .serialId(inventory.getSerialId())
                .quantity(BigDecimal.ONE)
                .siteId(inventory.getSiteId())
                .warehouseId(inventory.getWarehouseId())
                .locationId(inventory.getLocationId())
                .lotId(inventory.getLotId())
                .state(state)
                .build();
    }

    /**
     * Tao reservation TRANSFER, giu dong thoi snapshot vi tri nguon va dich.
     * Inventory van o nguon cho den khi approve thanh cong.
     */
    public static SerialTransaction ofTransfer(
            SerialInventory inventory,
            LotTransaction source,
            LotTransaction target,
            Long headerId,
            String state
    ) {
        return SerialTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(inventory.getCompanyId())
                .headerId(headerId)
                .transactionId(source.getInvTransactionId())
                .itemId(inventory.getItemId())
                .serialId(inventory.getSerialId())
                .quantity(BigDecimal.ONE)
                .siteId(source.getSiteId())
                .warehouseId(source.getWarehouseId())
                .locationId(source.getLocationId())
                .lotId(normalizeLotId(source.getLotId()))
                .toSiteId(target.getSiteId())
                .toWarehouseId(target.getWarehouseId())
                .toLocationId(target.getLocationId())
                .toLotId(normalizeLotId(target.getLotId()))
                .state(state)
                .build();
    }

    private static Long normalizeLotId(Long lotId) {
        return lotId == null || lotId == 0L ? null : lotId;
    }

}
