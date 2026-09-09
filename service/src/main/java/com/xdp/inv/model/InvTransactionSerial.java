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

@Entity
@Table(name = "inv_transaction_serial")
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvTransactionSerial extends PersistableEntity<Long> {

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

    @Column(name = "state")
    private String state;

    // Chi su dung cho giao dich dieu chuyen
    @Column(name = "to_site_id")
    private Long toSiteId;

    @Column(name = "to_warehouse_id")
    private Long toWarehouseId;

    @Column(name = "to_location_id")
    private Long toLocationId;

    @Column(name = "to_lot_id")
    private Long toLotId;

    public static InvTransactionSerial of(
            InvTransaction transaction,
            Serial serial,
            String state
    ) {
        return InvTransactionSerial.builder()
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

    public static InvTransactionSerial of(
            InvTransaction transaction,
            SerialInventory inventory,
            String state
    ) {
        return InvTransactionSerial.builder()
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

    public static InvTransactionSerial ofTransfer(
            SerialInventory inventory,
            LotTransaction source,
            LotTransaction target,
            Long headerId,
            String state
    ) {
        return InvTransactionSerial.builder()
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
