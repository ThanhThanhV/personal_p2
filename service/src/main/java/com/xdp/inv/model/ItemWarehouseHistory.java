package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Map;

@Entity
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_warehouse_history_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "item_warehouse_history_idx_item_warehouse_id", columnList = "companyId, itemWarehouseId"),
        @Index(name = "item_warehouse_history_idx_item_warehouse", columnList = "companyId, itemId, warehouseId"),
        @Index(name = "item_warehouse_history_idx_item_site", columnList = "companyId, itemId, siteId"),
        @Index(name = "item_warehouse_history_idx_week", columnList = "companyId, week"),
        @Index(name = "item_warehouse_history_idx_create_date", columnList = "companyId, siteId, warehouseId, itemId, createDate"),
        @Index(name = "item_warehouse_history_idx_header", columnList = "companyId, invHeaderId"),
        @Index(name = "item_warehouse_history_idx_transaction", columnList = "companyId, invTransactionId"),
        @Index(name = "item_warehouse_history_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseHistory extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    Long itemWarehouseId;

    String type; // Type tu lot (available, po, so, etc.)

    Long warehouseId;

    Long locationId;

    String locationType;

    Long siteId;

    Long itemId;

    Long invHeaderId;

    Long invTransactionId;

    Long lotTransactionId;

    String unit;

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
