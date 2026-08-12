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
 * Liên kết một phần lượng đã lấy với dòng GI thực tế.
 *
 * <p>Một execution lấy 50 có thể được GI thứ nhất dùng 40 và GI sau dùng 10;
 * bảng này giữ audit nhiều-nhiều và ngăn lượng đã lấy bị sử dụng hai lần.</p>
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

    @Column(nullable = false)
    Long pickingExecutionId;

    @Column(nullable = false)
    Long invHeaderId;

    @Column(nullable = false)
    Long invTransactionId;

    @Column(nullable = false, precision = 38, scale = 12)
    BigDecimal quantity;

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

    public void cancel(RequestContext context) {
        setStatus(ApplicationConstants.STATUS_CANCELLED);
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now());
    }
}
