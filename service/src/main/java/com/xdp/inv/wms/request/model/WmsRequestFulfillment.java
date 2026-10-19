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
 * Tiến độ và liên kết thực hiện nhu cầu, lưu tại {@code wms_request_fulfillment}.
 *
 * <p>Một dòng yêu cầu có thể có nhiều fulfillment theo phần giữ và chứng từ/task.
 * Bảng này theo dõi tiến độ; reservation thật nằm tại
 * {@link ItemWarehouseAllocation}, lô/vị trí thực lấy nằm tại picking execution.</p>
 *
 * <ul>
 *     <li>PICKING: tạo khi lập kế hoạch từ REQ-GI, có taskId/taskLineId,
 *     chưa có GI. claimedQuantity là lượng kế hoạch; pickedQuantity tăng khi lấy.</li>
 *     <li>GI: tạo khi GI nhận quyền giữ từ allocation REQ-GI, có allocation con.
 *     Lượng execution được GI sử dụng còn được ghi tại picking issue link.</li>
 *     <li>TRANSFER: tạo khi chứng từ điều chuyển nhận quyền giữ từ REQ-TRANSFER;
 *     liên kết vế nguồn LotTransaction, cập nhật transferredQuantity khi ghi sổ.</li>
 * </ul>
 *
 * <p>PICKING và GI có thể cùng theo dõi một nhu cầu; không cộng claimedQuantity
 * của mọi documentType để suy ra tổng reservation. Hủy claim/kế hoạch cập nhật
 * state và hoàn quyền giữ theo service, không xóa lịch sử.</p>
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

    /** Đầu phiếu và dòng WMS Request sở hữu phần nhu cầu này. */
    @Column(nullable = false)
    Long requestHeaderId;

    @Column(nullable = false)
    Long requestLineId;

    /** Allocation cha của REQ-GI/REQ-TRANSFER, xác định bucket đã giữ tồn. */
    @Column(nullable = false)
    Long requestAllocationId;

    /** Đầu phiếu GI/TRANSFER; null với fulfillment PICKING sinh trước GI. */
    @Column(nullable = true)
    Long invHeaderId;

    /** Dòng InvTransaction của GI; để trống đối với fulfillment TRANSFER. */
    @Column(nullable = true)
    Long invTransactionId;

    /** Vế nguồn LotTransaction của TRANSFER; để trống đối với GI/PICKING. */
    Long lotTransactionId;

    /** Allocation con của GI/TRANSFER; null với fulfillment PICKING. */
    @Column(nullable = true)
    Long documentAllocationId;

    /** Task Picking lập từ REQ-GI; không cần có GI để lập kế hoạch lấy hàng. */
    Long taskId;

    /** Dòng kế hoạch tương ứng; một task line có thể có nhiều lần thực lấy. */
    Long taskLineId;

    /** Phân biệt fulfillment PICKING, GI hay TRANSFER khi tổng hợp số lượng. */
    @Column(nullable = false, length = 10)
    String documentType;

    /** Lượng kế hoạch với PICKING; lượng nhận quyền giữ với GI/TRANSFER. */
    @Column(nullable = false)
    BigDecimal claimedQuantity;

    /** Lượng thực hiện task; với TRANSFER là tiến độ di chuyển trước posting. */
    @Column(nullable = false)
    @Builder.Default
    BigDecimal pickedQuantity = BigDecimal.ZERO;

    /** Lượng xuất được lifecycle GI ghi nhận; khác lượng mới lấy hàng. */
    @Column(nullable = false)
    @Builder.Default
    BigDecimal issuedQuantity = BigDecimal.ZERO;

    /** Lượng điều chuyển đã ghi sổ; không chỉ là lượng task đã di chuyển vật lý. */
    @Column(nullable = false)
    @Builder.Default
    BigDecimal transferredQuantity = BigDecimal.ZERO;

    /** Chênh lệch claim được duyệt qua variance; dương là tăng, âm là giảm. */
    @Column(nullable = false)
    @Builder.Default
    BigDecimal varianceQuantity = BigDecimal.ZERO;

    /** Snapshot lý do/quyết định variance để đối soát ngay trên fulfillment. */
    @Column(columnDefinition = "TEXT")
    String varianceReason;

    @Column(length = 20)
    String varianceState;

    String varianceApprovedBy;

    Instant varianceApprovedAt;

    /** WmsFulfillmentState theo tiến độ; tách khỏi status kế thừa và workflow. */
    @Column(nullable = false, length = 20)
    String state;

    /** Tạo liên kết GI nhận phần giữ; không tự cập nhật số dư allocation cha/con. */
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

    /** Ghi kế hoạch Picking trên phần tồn REQ-GI đã giữ, không giữ tồn lần hai. */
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

    /** Tạo liên kết claim giữa REQ-TRANSFER và vế nguồn chứng từ điều chuyển. */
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
     * Ghi snapshot claim mới và audit sau khi variance được duyệt.
     *
     * <p>Service phải điều chỉnh allocation, dòng GI và kế hoạch trước khi gọi;
     * method này chỉ cập nhật fulfillment, không ghi sổ hay di chuyển hàng.</p>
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
