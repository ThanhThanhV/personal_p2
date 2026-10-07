package com.xdp.inv.wms.request.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.model.LotTransaction;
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
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Bảng liên kết vòng đời thực hiện một dòng yêu cầu kho.
 *
 * <p>Mỗi bản ghi cho biết một phần số lượng của REQ-GI/REQ-TRANSFER đã được chứng từ
 * thực tế nào claim và hoàn thành. Bảng này phục vụ đối soát tiến độ; tồn giữ
 * thực tế vẫn nằm tại {@link ItemWarehouseAllocation}.</p>
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_request_fulfillment", indexes = {
        @Index(name = "wms_fulfillment_idx_request_line", columnList = "companyId,requestLineId,state"),
        @Index(name = "wms_fulfillment_idx_inv_transaction", columnList = "companyId,invTransactionId,state"),
        @Index(name = "wms_fulfillment_idx_request_allocation", columnList = "companyId,requestAllocationId,state"),
        @Index(name = "wms_fulfillment_idx_inv_header", columnList = "companyId,invHeaderId,state")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestFulfillment extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long requestHeaderId;

    @Column(nullable = false)
    Long requestLineId;

    @Column(nullable = false)
    Long requestAllocationId;

    /** Null với fulfillment PICKING được tạo trước chứng từ GI thực tế. */
    @Column(nullable = true)
    Long invHeaderId;

    /** Dòng InvTransaction của GI; để trống đối với TRN. */
    @Column(nullable = true)
    Long invTransactionId;

    /** Vế nguồn LotTransaction của TRN; để trống đối với GI. */
    Long lotTransactionId;

    /** Allocation con thuộc chứng từ GI hoặc TRN. */
    /** Null với PICKING; chỉ có sau khi GI/TRN claim allocation thực tế. */
    @Column(nullable = true)
    Long documentAllocationId;

    /** Task/line Picking được tạo trước GI trong outbound flow chuẩn. */
    Long taskId;

    Long taskLineId;

    @Column(nullable = false, length = 10)
    String documentType;

    @Column(nullable = false)
    BigDecimal claimedQuantity;

    @Column(nullable = false)
    @Builder.Default
    BigDecimal pickedQuantity = BigDecimal.ZERO;

    @Column(nullable = false)
    @Builder.Default
    BigDecimal issuedQuantity = BigDecimal.ZERO;

    @Column(nullable = false)
    @Builder.Default
    BigDecimal transferredQuantity = BigDecimal.ZERO;

    @Column(nullable = false)
    @Builder.Default
    BigDecimal varianceQuantity = BigDecimal.ZERO;

    @Column(columnDefinition = "TEXT")
    String varianceReason;

    @Column(length = 20)
    String varianceState;

    String varianceApprovedBy;

    Instant varianceApprovedAt;

    @Column(nullable = false, length = 20)
    String state;

    public static WmsRequestFulfillment claimed(
            RequestContext context,
            Long requestHeaderId,
            Long requestLineId,
            ItemWarehouseAllocation parent,
            InvHeader giHeader,
            InvTransaction transaction,
            ItemWarehouseAllocation child,
            BigDecimal quantity
    ) {
        return WmsRequestFulfillment.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .requestHeaderId(requestHeaderId)
                .requestLineId(requestLineId)
                .requestAllocationId(parent.getId())
                .invHeaderId(giHeader.getId())
                .invTransactionId(transaction.getId())
                .documentAllocationId(child.getId())
                .documentType(ApplicationConstants.TransactionType.GI.getValue())
                .claimedQuantity(quantity)
                .pickedQuantity(BigDecimal.ZERO)
                .issuedQuantity(BigDecimal.ZERO)
                .transferredQuantity(BigDecimal.ZERO)
                .varianceQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.CLAIMED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .build();
    }

    /** Tạo liên kết giữ chỗ cho Picking từ REQ-GI trước khi có chứng từ GI. */
    public static WmsRequestFulfillment pickingPlanned(
            RequestContext context,
            Long requestHeaderId,
            Long requestLineId,
            ItemWarehouseAllocation requestAllocation,
            Long taskId,
            Long taskLineId,
            BigDecimal quantity
    ) {
        return WmsRequestFulfillment.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .requestHeaderId(requestHeaderId)
                .requestLineId(requestLineId)
                .requestAllocationId(requestAllocation.getId())
                .taskId(taskId)
                .taskLineId(taskLineId)
                .documentType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .claimedQuantity(quantity)
                .pickedQuantity(BigDecimal.ZERO)
                .issuedQuantity(BigDecimal.ZERO)
                .transferredQuantity(BigDecimal.ZERO)
                .varianceQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.PICKING_PLANNED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .build();
    }

    /** Tạo liên kết claim giữa REQ-TRANSFER và vế nguồn của chứng từ TRN. */
    public static WmsRequestFulfillment claimedTransfer(
            RequestContext context,
            Long requestHeaderId,
            Long requestLineId,
            ItemWarehouseAllocation parent,
            InvHeader transferHeader,
            LotTransaction source,
            ItemWarehouseAllocation child,
            BigDecimal quantity
    ) {
        return WmsRequestFulfillment.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .requestHeaderId(requestHeaderId)
                .requestLineId(requestLineId)
                .requestAllocationId(parent.getId())
                .invHeaderId(transferHeader.getId())
                .lotTransactionId(source.getId())
                .documentAllocationId(child.getId())
                .documentType(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .claimedQuantity(quantity)
                .pickedQuantity(BigDecimal.ZERO)
                .issuedQuantity(BigDecimal.ZERO)
                .transferredQuantity(BigDecimal.ZERO)
                .varianceQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.CLAIMED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .build();
    }

    /**
     * Ghi nhận mức claim mới sau khi variance được duyệt.
     *
     * <p>Giữ toàn bộ thông tin audit tại fulfillment để màn hình GI và báo cáo
     * không phải suy diễn lại từ lịch sử phê duyệt.</p>
     */
    public void approveVariance(
            RequestContext context,
            BigDecimal newClaimedQuantity,
            BigDecimal variance,
            String reason
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        this.claimedQuantity = newClaimedQuantity;
        this.varianceQuantity = variance;
        this.varianceReason = reason;
        this.varianceState =
                ApplicationConstants.WmsOutboundDecisionState.APPROVED.getCode();
        this.varianceApprovedBy = requester;
        this.varianceApprovedAt = now;
        this.setUpdateBy(requester);
        this.setModifiedDate(now);
    }
}
