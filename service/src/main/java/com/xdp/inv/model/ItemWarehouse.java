package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

/**
 * Số dư tồn chính thức theo bucket, lưu tại bảng {@code item_warehouse}.
 *
 * <p>Bucket theo company/hàng/site/kho/vị trí và loại vị trí; tồn theo lô nằm
 * tại {@link LotMaster}, tồn vật lý đã cất nằm tại {@link ItemLocation}.
 * Vị trí của bucket chính thức có thể khác vị trí WMS thực lấy sau Put-away.</p>
 *
 * <p>Gửi duyệt REQ-GI/REQ-TRANSFER tạo {@link ItemWarehouseAllocation}, tăng
 * phần giữ và giảm available, chưa giảm onHand. GI/TRANSFER claim chuyển quyền
 * giữ từ request, không cộng giữ lần hai. GR/GI/TRANSFER ghi sổ mới làm thay
 * đổi tồn chính thức; Picking/Put-away không tự ghi sổ bucket này.</p>
 *
 * <p>available = onHand - allocated; các thành phần allocatedSo/Gi/Transfer
 * phải được xử lý đồng bộ theo bộ tính tồn hiện hữu, cùng tenant và transaction.</p>
 */
@Entity
@Setter
@Getter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "item_warehouse_idx_item_id", columnList = "companyId, itemId"),
        @Index(name = "item_warehouse_idx_item_available_id", columnList = "companyId, itemId, available"),
        @Index(name = "item_warehouse_idx_warehouse_id", columnList = "companyId, warehouseId"),
        @Index(name = "item_warehouse_idx_location_id", columnList = "companyId, locationId"),
        @Index(name = "item_warehouse_idx_site_id", columnList = "companyId, siteId"),
        @Index(name = "item_warehouse_idx_item_warehouse_id", columnList = "companyId, itemId, warehouseId"),
        @Index(name = "item_warehouse_idx_item_site_id", columnList = "companyId, itemId, siteId"),
        @Index(name = "item_warehouse_idx_site_warehouse_id", columnList = "companyId, siteId, warehouseId"),
        @Index(name = "item_warehouse_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouse extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    @Column(nullable = false)
    Long itemId;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long warehouseId;

    /** Vị trí bucket chính thức, được snapshot vào inventoryLocationId của Picking. */
    Long locationId;

    String locationType;

    String unit;

    /** Tồn khả dụng chính thức = onHand - allocated, khác số dư vật lý WMS. */
    @Column(precision = 38, scale = 6)
    BigDecimal available;

    /** Tồn đã ghi sổ; gửi duyệt/lấy hàng không tự giảm đại lượng này. */
    @Column(precision = 38, scale = 6)
    BigDecimal onHand;

    /** Tổng phần giữ tồn chính thức, được đồng bộ cùng các thành phần giữ. */
    @Column(precision = 38, scale = 6)
    BigDecimal allocated;

    /** Thành phần giữ cho đơn bán hàng. */
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal allocatedSo = BigDecimal.ZERO;

    /** Thành phần giữ cho yêu cầu xuất/GI; claim request không giữ trùng hai lần. */
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal allocatedGi = BigDecimal.ZERO;

    /** Thành phần giữ nguồn cho yêu cầu/chứng từ điều chuyển. */
    @Builder.Default
    BigDecimal allocatedTransfer = BigDecimal.ZERO;

    // Số lượng PO còn lại
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal quantityPo = BigDecimal.ZERO;

    // Số lượng PP còn lại
    @Builder.Default
    @Column(precision = 38, scale = 6)
    BigDecimal quantityPp = BigDecimal.ZERO;

}
