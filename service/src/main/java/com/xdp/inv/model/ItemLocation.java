package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

/**
 * Số dư hàng vật lý tại vị trí WMS, lưu tại bảng {@code item_location}.
 *
 * <p>Chiều tồn gồm company/site/kho/vị trí/hàng/lô. {@link ItemWarehouse} và
 * {@link LotMaster} là tồn chính thức; row này cho biết hàng đã được cất hay
 * di chuyển đến đâu. Có tồn chính thức không đồng nghĩa đã có tồn vị trí.</p>
 *
 * <ul>
 *     <li>GR ghi sổ chưa tăng row này; execute PUT_AWAY mới tạo/cộng tồn đích.</li>
 *     <li>PICKING ITEM_LOCATION + CONFIRM_ONLY chưa giảm tồn khi lấy, GI dispatch
 *     mới giảm nguồn. MOVE_TO_STAGING giảm nguồn/tăng staging lúc lấy, GI giảm staging.</li>
 *     <li>PICKING OFFICIAL_STOCK không tạo/trừ tồn nguồn giả. CONFIRM_ONLY không
 *     đổi bảng này; MOVE_TO_STAGING chỉ cộng staging rồi GI giảm staging.</li>
 *     <li>TRANSFER execute giảm nguồn/tăng đích; Core ghi sổ tồn chính thức sau
 *     khi đủ điều kiện. Hoàn movement trước posting phải ghi biến động đảo.</li>
 * </ul>
 *
 * <p>{@code available = onHand - allocated} là số dư vị trí. Lượng còn được lập
 * Picking còn phải trừ kế hoạch/lượng đã lấy chưa xuất theo service; không chỉ
 * đọc available để kết luận hàng chưa được ai chọn. Mỗi movement thực sự ghi
 * {@link ItemLocationHistory} trong cùng transaction cập nhật số dư.</p>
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

    /** Vị trí vật lý leaf của kho; không phải bucket chính thức giữ trên allocation. */
    @Column(nullable = false)
    Long locationId;

    @Column(nullable = false)
    Long itemId;

    /** LotMaster của hàng tại vị trí; Picking chỉ sử dụng lô hợp lệ, không để thiếu. */
    Long lotId;

    /** Mã quét vật lý tại vị trí, không thay thế lotId của lô chính thức. */
    @Column(length = 120)
    String locationLotCode;

    String locationType;

    String unit;

    /** Lượng đang nằm tại vị trí, không phải tổng tồn chính thức của kho. */
    @Column(nullable = false)
    @Builder.Default
    BigDecimal onHand = BigDecimal.ZERO;

    /** Phần giữ trên số dư vị trí; khác reservation ItemWarehouseAllocation. */
    @Column(nullable = false)
    @Builder.Default
    BigDecimal allocated = BigDecimal.ZERO;

    /** onHand - allocated; chưa thay thế phép trừ kế hoạch/execution đang mở. */
    @Column(nullable = false)
    @Builder.Default
    BigDecimal available = BigDecimal.ZERO;

    /** Thành phần giữ SO trên số dư vị trí, nếu luồng nghiệp vụ sử dụng. */
    @Builder.Default
    BigDecimal allocatedSo = BigDecimal.ZERO;

    /** Thành phần giữ GI trên số dư vị trí; không tự động là tổng kế hoạch Picking. */
    @Builder.Default
    BigDecimal allocatedGi = BigDecimal.ZERO;

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

}
