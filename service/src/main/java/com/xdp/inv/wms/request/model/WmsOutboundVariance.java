package com.xdp.inv.wms.request.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
 * Đề nghị đổi lượng claim GI, lưu tại {@code wms_outbound_variance}.
 *
 * <p>Gắn với một {@link WmsRequestFulfillment} của GI chưa ghi sổ. Lưu PENDING
 * chỉ chụp claim cũ và lượng muốn xuất; duyệt qua WmsOutboundVarianceService
 * mới điều chỉnh allocation, dòng GI, kế hoạch Picking và snapshot fulfillment.
 * Từ chối không thay đổi claim.</p>
 *
 * <p>Service áp dụng chính sách xuất thiếu/vượt và không cho giảm dưới lượng đã
 * lấy. Đây không phải bút toán điều chỉnh tồn và không tự thay đổi tổng nhu cầu
 * REQ-GI; thay đổi nhu cầu đi qua {@link WmsOutboundAmendment}.</p>
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_outbound_variance", indexes = {
        @Index(
                name = "wms_out_variance_idx_fulfillment",
                columnList = "companyId,fulfillmentId,state"
        )
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsOutboundVariance extends PersistableEntity<Long> {

    @Id
    Long id;

    /** Yêu cầu và dòng nhu cầu mà GI đang nhận quyền giữ. */
    @Column(nullable = false)
    Long requestHeaderId;

    @Column(nullable = false)
    Long requestLineId;

    /** Fulfillment GI cần đổi claim; không phải fulfillment kế hoạch PICKING. */
    @Column(nullable = false)
    Long fulfillmentId;

    /** Đầu phiếu và dòng GI được điều chỉnh trong cùng companyId. */
    @Column(nullable = false)
    Long invHeaderId;

    @Column(nullable = false)
    Long invTransactionId;

    /** Snapshot claim tại lúc lập đề nghị, giữ nguyên để đối soát. */
    @Column(nullable = false)
    BigDecimal previousClaimedQuantity;

    /** Tổng lượng GI muốn xuất sau điều chỉnh, không phải delta. */
    @Column(nullable = false)
    BigDecimal requestedIssueQuantity;

    /** requestedIssueQuantity - previousClaimedQuantity; dương tăng, âm giảm. */
    @Column(nullable = false)
    BigDecimal varianceQuantity;

    /** Lý do đề nghị đổi lượng xuất. */
    @Column(nullable = false, columnDefinition = "TEXT")
    String reason;

    /** WmsOutboundDecisionState: PENDING, APPROVED hoặc REJECTED. */
    @Column(nullable = false, length = 20)
    String state;

    /** Lý do chấp nhận/từ chối của người quyết định. */
    @Column(columnDefinition = "TEXT")
    String decisionReason;

    /** Người và thời điểm ra quyết định. */
    String decidedBy;

    Instant decidedAt;

    /** Chụp claim hiện tại; không tự giữ thêm, nhả tồn hay ghi sổ. */
    public static WmsOutboundVariance pending(
            RequestContext context,
            WmsRequestFulfillment fulfillment,
            BigDecimal requestedQuantity,
            String reason
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        return WmsOutboundVariance.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .requestHeaderId(fulfillment.getRequestHeaderId())
                .requestLineId(fulfillment.getRequestLineId())
                .fulfillmentId(fulfillment.getId())
                .invHeaderId(fulfillment.getInvHeaderId())
                .invTransactionId(fulfillment.getInvTransactionId())
                .previousClaimedQuantity(fulfillment.getClaimedQuantity())
                .requestedIssueQuantity(requestedQuantity)
                .varianceQuantity(requestedQuantity.subtract(
                        fulfillment.getClaimedQuantity()
                ))
                .reason(reason.trim())
                .state(ApplicationConstants.WmsOutboundDecisionState.PENDING.getCode())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(requester)
                .updateBy(requester)
                .createDate(now)
                .modifiedDate(now)
                .isNew(true)
                .build();
    }

    /** Ghi quyết định; service phải xử lý các bảng liên quan trong transaction. */
    public void decide(
            RequestContext context,
            ApplicationConstants.WmsOutboundDecisionState decision,
            String reason
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        this.state = decision.getCode();
        this.decisionReason = reason;
        this.decidedBy = requester;
        this.decidedAt = now;
        this.setUpdateBy(requester);
        this.setModifiedDate(now);
    }
}
