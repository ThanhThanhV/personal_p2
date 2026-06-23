package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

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
                        columnList = "companyId, transDate, siteCode, warehouseCode, itemCode"
                ),
                @Index(
                        name = "item_warehouse_history_idx_stock_key",
                        columnList = "companyId, itemCode, siteCode, warehouseCode, locationCode"
                ),
                @Index(
                        name = "item_warehouse_history_idx_item",
                        columnList = "companyId, itemCode, transDate"
                ),
                @Index(
                        name = "item_warehouse_history_idx_warehouse",
                        columnList = "companyId, warehouseCode, transDate"
                ),
                @Index(
                        name = "item_warehouse_history_idx_location",
                        columnList = "companyId, warehouseCode, locationCode, transDate"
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

    @Deprecated
    Long warehouseId;

    String warehouseCode;

    @Deprecated
    Long locationId;

    String locationCode;

    String locationType;

    @Deprecated
    Long siteId;

    String siteCode;

    @Deprecated
    Long itemId;

    String itemCode;

    Long invHeaderId;

    Long invTransactionId;

    Long lotTransactionId;

    String unit;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant transDate;

    Double quantity;

    // Ton kho thuc te = onHand - allocated
    Double available;

    // So luong hang thuc te
    Double onHand;

    // So luong giu
    Double allocated;

    // So luong giu cua Don ban hang
    @Builder.Default
    Double allocatedSo = 0D;

    // So luong giu cua Xuat kho
    @Builder.Default
    Double allocatedGi = 0D;

    // Chung tu huy
    Boolean cancelled;

    String week;

    String action;

    String command;

    @Column(columnDefinition = "text")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> oldData;

}
