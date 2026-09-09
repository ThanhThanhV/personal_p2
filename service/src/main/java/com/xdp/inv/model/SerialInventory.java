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

    @Column(name = "quantity", nullable = false)
    @Builder.Default
    private BigDecimal quantity = BigDecimal.ONE;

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

    public static SerialInventory of(
            RequestContext context,
            InvTransactionSerial history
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
