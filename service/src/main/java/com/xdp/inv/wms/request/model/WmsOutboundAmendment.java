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

import java.time.Instant;

/**
 * Phiếu phiên bản điều chỉnh cho một yêu cầu xuất kho đã duyệt.
 *
 * <p>Amendment chỉ lưu đề nghị thay đổi và audit phê duyệt. Tồn giữ cùng dòng
 * yêu cầu gốc chỉ thay đổi khi amendment được duyệt.</p>
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_outbound_amendment", indexes = {
        @Index(
                name = "wms_out_amendment_idx_request",
                columnList = "companyId,requestHeaderId,versionNo"
        )
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsOutboundAmendment extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long requestHeaderId;

    @Column(nullable = false)
    Integer versionNo;

    @Column(nullable = false, columnDefinition = "TEXT")
    String reason;

    @Column(nullable = false, length = 20)
    String state;

    @Column(columnDefinition = "TEXT")
    String decisionReason;

    String decidedBy;

    Instant decidedAt;

    public static WmsOutboundAmendment pending(
            RequestContext context,
            Long requestHeaderId,
            Integer versionNo,
            String reason
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        return WmsOutboundAmendment.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .requestHeaderId(requestHeaderId)
                .versionNo(versionNo)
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
