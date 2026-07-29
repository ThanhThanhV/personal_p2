package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

/**
 * Entity đại diện cho Tồn kho Vị trí Chi tiết (Location Stock).
 * Tách biệt với ItemWarehouse để theo dõi tồn kho thực tế và khả dụng tới từng Vị trí (Location - Leaf node).
 * Tồn kho cấp Kho (ItemWarehouse) vẫn hoạt động độc lập như bình thường.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "item_location", indexes = {
        @Index(name = "idx_item_loc_company", columnList = "companyId"),
        @Index(name = "idx_item_loc_site", columnList = "companyId, siteId"),
        @Index(name = "idx_item_loc_wh", columnList = "companyId, warehouseId"),
        @Index(name = "idx_item_loc_loc", columnList = "companyId, locationId"),
        @Index(name = "idx_item_loc_item", columnList = "companyId, itemId"),
        @Index(name = "idx_item_loc_lot", columnList = "companyId, lotId"),
        @Index(name = "idx_item_loc_key", columnList = "companyId, siteId, warehouseId, locationId, itemId, lotId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemLocation extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    @Column(nullable = false)
    Long locationId;

    @Column(nullable = false)
    Long itemId;

    Long lotId;

    /** Mã quét vật lý của lô tại vị trí; lotId vẫn là lô tồn chính thức. */
    @Column(length = 120)
    String locationLotCode;

    String locationType;

    String unit;

    // Tồn thực tế tại vị trí
    @Column(nullable = false)
    @Builder.Default
    BigDecimal onHand = BigDecimal.ZERO;

    // Số lượng giữ chỗ tại vị trí
    @Column(nullable = false)
    @Builder.Default
    BigDecimal allocated = BigDecimal.ZERO;

    // Tồn khả dụng tại vị trí = onHand - allocated
    @Column(nullable = false)
    @Builder.Default
    BigDecimal available = BigDecimal.ZERO;

    @Builder.Default
    BigDecimal allocatedSo = BigDecimal.ZERO;

    @Builder.Default
    BigDecimal allocatedGi = BigDecimal.ZERO;

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

}
