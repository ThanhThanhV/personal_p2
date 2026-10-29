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
 * Lịch sử biến động vật lý WMS, lưu tại {@code item_location_history}.
 *
 * <p>Mỗi row mô tả một vế tăng/giảm của {@link ItemLocation}, kèm số dư sau
 * biến động. PUT_AWAY ghi vế tăng đích; staging/TRANSFER ghi hai vế khi có
 * movement; dispatch ghi vế giảm. CONFIRM_ONLY chưa có movement thì không
 * sinh lịch sử chỉ vì xác nhận Picking.</p>
 *
 * <p>Tham chiếu chứng từ có thể null khi Picking từ REQ-GI xảy ra trước GI;
 * refHeaderCode/refId vẫn giữ nguồn của task line. Không đổi ID dòng request
 * thành ID InvTransaction khi tra cứu. Hoàn movement ghi row đảo để truy vết,
 * không xóa row cũ. Lịch sử này khác lịch sử tồn chính thức
 * ItemWarehouseHistory/LotHistory.</p>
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

    /** Row số dư vị trí bị tác động, trong cùng companyId. */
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

    /** Đầu phiếu kho nếu movement có tham chiếu chứng từ; Picking trước GI có thể null. */
    Long invHeaderId;

    /** Dòng InvTransaction nếu xác định được; không dùng ID WmsRequestLine thay thế. */
    Long invTransactionId;

    /** Chi tiết giao dịch lô tương ứng nếu writer resolve được. */
    Long lotTransactionId;

    /** Loại tác vụ/chứng từ tạo movement, ví dụ PUT_AWAY, PICKING, TRANSFER. */
    String transType;

    String unit;

    /** Thời điểm nghiệp vụ của movement; khác createDate ghi nhận audit. */
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant transDate;

    /** Độ lớn biến động; command cho biết chiều tăng hay giảm. */
    BigDecimal quantity;

    /** Snapshot số dư SAU biến động, không phải delta. */
    BigDecimal onHand;

    /** Snapshot phần giữ tại vị trí sau biến động. */
    BigDecimal allocated;

    /** Snapshot onHand - allocated sau biến động. */
    BigDecimal available;

    /** INCREASE hoặc DECREASE; không suy chiều từ dấu của quantity. */
    String command;

    String action;

    /** Mã đầu phiếu nguồn task/movement; ví dụ REQ-GI hoặc GI. */
    String refHeaderCode;

    /** ID dòng nguồn theo loại tham chiếu của writer, không mặc định là dòng GI. */
    Long refId;

    /** Dấu hiệu movement đảo/hủy nếu writer cung cấp; không có nghĩa xóa lịch sử. */
    Boolean cancelled;

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

}
