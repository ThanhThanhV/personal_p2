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
 * Phiếu xin duyệt chênh lệch số lượng xuất của một fulfillment/GI line.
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

    @Column(nullable = false)
    Long requestHeaderId;

    @Column(nullable = false)
    Long requestLineId;

    @Column(nullable = false)
    Long fulfillmentId;

    @Column(nullable = false)
    Long invHeaderId;

    @Column(nullable = false)
    Long invTransactionId;

    @Column(nullable = false)
    BigDecimal previousClaimedQuantity;

    @Column(nullable = false)
    BigDecimal requestedIssueQuantity;

    @Column(nullable = false)
    BigDecimal varianceQuantity;

    @Column(nullable = false, columnDefinition = "TEXT")
    String reason;

    @Column(nullable = false, length = 20)
    String state;

    @Column(columnDefinition = "TEXT")
    String decisionReason;

    String decidedBy;

    Instant decidedAt;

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
