package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

@Entity
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "item_warehouse_history",
        indexes = {
                @Index(
                        name = "item_warehouse_history_idx_main",
                        columnList = "companyId, transDate, siteId, warehouseId, itemId"
                ),
                @Index(
                        name = "item_warehouse_history_idx_stock_key",
                        columnList = "companyId, itemId, siteId, warehouseId, locationId"
                ),
                @Index(
                        name = "item_warehouse_history_idx_item",
                        columnList = "companyId, itemId, transDate"
                ),
                @Index(
                        name = "item_warehouse_history_idx_latest_stock",
                        columnList = "companyId, itemWarehouseId, transDate, id"
                ),
                @Index(
                        name = "item_warehouse_history_idx_warehouse",
                        columnList = "companyId, warehouseId, transDate"
                ),
                @Index(
                        name = "item_warehouse_history_idx_location",
                        columnList = "companyId, warehouseId, locationId, transDate"
                ),
                @Index(
                        name = "item_warehouse_history_idx_header",
                        columnList = "companyId, invHeaderId"
                ),
                @Index(
                        name = "item_warehouse_history_idx_transaction",
                        columnList = "companyId, invTransactionId"
                ),
                @Index(
                        name = "item_warehouse_history_idx_type",
                        columnList = "companyId, type, transDate"
                ),
                @Index(
                        name = "item_warehouse_history_idx_action_command",
                        columnList = "companyId, action, command, transDate"
                ),
                @Index(
                        name = "item_warehouse_history_idx_status",
                        columnList = "companyId, status"
                )
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseHistory extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    Long itemWarehouseId;

    String type; // Type tu lot (available, po, so, etc.)

    @Column(nullable = false)
    Long warehouseId;

    Long locationId;

    String locationType;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long itemId;

    Long invHeaderId;

    Long invTransactionId;

    Long lotTransactionId;

    String unit;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant transDate;

    @Column(precision = 38, scale = 6)
    BigDecimal quantity;

    // Ton kho thuc te = onHand - allocated
    @Column(precision = 38, scale = 6)
    BigDecimal available;

    // So luong hang thuc te
    @Column(precision = 38, scale = 6)
    BigDecimal onHand;

    // So luong giu
    @Column(precision = 38, scale = 6)
    BigDecimal allocated;

    // So luong giu cua Don ban hang
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal allocatedSo = BigDecimal.ZERO;

    // So luong giu cua Xuat kho
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal allocatedGi = BigDecimal.ZERO;

    // Chung tu huy
    Boolean cancelled;

    String week;

    String action;

    String command;

    @Column(columnDefinition = "text")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> oldData;

}
