package com.xdp.inv.wms.operation.model;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Quyền sử dụng lượng đã lấy của GI, lưu tại {@code wms_picking_issue_link}.
 *
 * <p>Lượt lấy từ REQ-GI có trước GI; bảng này nối từng phần
 * {@link WmsPickingExecution} với dòng GI khi gửi duyệt/claim. Ví dụ lấy 50,
 * GI thứ nhất nhận 40, GI tiếp theo nhận 10. Service trừ tổng link ACTIVE khi
 * tính lượng còn tham chiếu để tránh sử dụng hai lần.</p>
 *
 * <p>Lưu GI giữ lựa chọn execution trong inv_transaction.picking_execution_id;
 * snapshot đó chưa là claim. Link ACTIVE mới thể hiện phần GI đã nhận. Link
 * vẫn ACTIVE sau ghi sổ; không suy ra trạng thái posting chỉ từ status của link.</p>
 *
 * <p>Hủy GI chưa ghi sổ hủy link và trả claim về REQ-GI, giữ lượng đã lấy cho
 * GI sau. {@link #cancel(RequestContext)} chỉ đổi hiệu lực/audit row, không tự
 * nhả allocation hay di chuyển hàng. Mọi quan hệ phải cùng companyId.</p>
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Table(name = "wms_picking_issue_link", indexes = {
        @Index(name = "wms_pick_issue_idx_execution", columnList = "companyId,pickingExecutionId,status"),
        @Index(name = "wms_pick_issue_idx_gi", columnList = "companyId,invHeaderId,invTransactionId,status")
})
public class WmsPickingIssueLink extends PersistableEntity<Long> {

    @Id
    Long id;

    /** Execution thực lấy được GI sử dụng; không phải ID task hay task line. */
    @Column(nullable = false)
    Long pickingExecutionId;

    /** Đầu phiếu GI đang nhận quyền sử dụng phần lượng đã lấy. */
    @Column(nullable = false)
    Long invHeaderId;

    /** Dòng GI tham chiếu nhu cầu, lô và bucket tương ứng execution. */
    @Column(nullable = false)
    Long invTransactionId;

    /** Phần lượng execution được dòng GI này nhận, không phải tổng execution. */
    @Column(nullable = false, precision = 38, scale = 12)
    BigDecimal quantity;

    /** Tạo link ACTIVE sau khi service kiểm tra lượng còn lại và quan hệ nguồn. */
    public static WmsPickingIssueLink of(
            RequestContext context,
            Long pickingExecutionId,
            Long invHeaderId,
            Long invTransactionId,
            BigDecimal quantity
    ) {
        return WmsPickingIssueLink.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .pickingExecutionId(pickingExecutionId)
                .invHeaderId(invHeaderId)
                .invTransactionId(invTransactionId)
                .quantity(quantity)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .build();
    }

    /** Vô hiệu claim row, giữ dấu vết; service xử lý allocation và các bảng khác. */
    public void cancel(RequestContext context) {
        setStatus(ApplicationConstants.STATUS_CANCELLED);
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now());
    }
}
