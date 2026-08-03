package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Entity ghi nhận Lịch sử Biến động Tồn kho Chi tiết theo Vị trí (Location History).
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "item_location_history", indexes = {
        @Index(name = "idx_item_loc_hist_main", columnList = "companyId, transDate, siteId, warehouseId, locationId, itemId"),
        @Index(name = "idx_item_loc_hist_item", columnList = "companyId, itemId, transDate"),
        @Index(name = "idx_item_loc_hist_header", columnList = "companyId, invHeaderId"),
        @Index(name = "idx_item_loc_hist_transaction", columnList = "companyId, invTransactionId"),
        @Index(name = "idx_item_loc_hist_loc", columnList = "companyId, locationId, transDate")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemLocationHistory extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    Long itemLocationId;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    @Column(nullable = false)
    Long locationId;

    @Column(nullable = false)
    Long itemId;

    Long lotId;

    Long invHeaderId;

    Long invTransactionId;

    Long lotTransactionId;

    String transType;

    String unit;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant transDate;

    BigDecimal quantity;

    BigDecimal onHand;

    BigDecimal allocated;

    BigDecimal available;

    String command; // INCREASE, DECREASE

    String action;

    String refHeaderCode;

    Long refId;

    Boolean cancelled;

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

}
