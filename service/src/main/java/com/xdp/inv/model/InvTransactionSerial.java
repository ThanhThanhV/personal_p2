package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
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


}
