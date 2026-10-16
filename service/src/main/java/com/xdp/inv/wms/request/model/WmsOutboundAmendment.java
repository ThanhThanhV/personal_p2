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
 * Đề nghị điều chỉnh REQ-GI đã duyệt, lưu tại {@code wms_outbound_amendment}.
 *
 * <p>{@link WmsOutboundAmendmentLine} giữ snapshot số lượng cũ/mới và các dòng
 * cần bổ sung. Tạo đề nghị PENDING chưa sửa nhu cầu hay tồn giữ; khi APPROVED,
 * WmsOutboundAmendmentService mới cập nhật request line và reservation trong
 * cùng transaction. REJECTED chỉ lưu kết quả quyết định.</p>
 *
 * <p>Service kiểm tra không giảm nhu cầu xuống dưới phần đã claim/thực hiện.
 * Đây là điều chỉnh nhu cầu, khác {@link WmsOutboundVariance} điều chỉnh lượng
 * GI nhận quyền giữ. {@code state} là quyết định, {@code status} là hiệu lực row.</p>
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

    /** ID WmsRequestHeader loại REQ-GI, trong cùng companyId. */
    @Column(nullable = false)
    Long requestHeaderId;

    /** Số thứ tự đề nghị trong một yêu cầu; không phải optimistic lock version. */
    @Column(nullable = false)
    Integer versionNo;

    /** Giải trình của người đề nghị điều chỉnh. */
    @Column(nullable = false, columnDefinition = "TEXT")
    String reason;

    /** WmsOutboundDecisionState: PENDING, APPROVED hoặc REJECTED. */
    @Column(nullable = false, length = 20)
    String state;

    /** Giải trình của người quyết định; khác lý do đề nghị ban đầu. */
    @Column(columnDefinition = "TEXT")
    String decisionReason;

    /** Người và thời điểm chấp nhận/từ chối, để truy vết quyết định. */
    String decidedBy;

    Instant decidedAt;

    /** Khởi tạo đề nghị; không sửa request line hay reservation. */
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

    /** Ghi quyết định và audit; service sở hữu validation và áp dụng thay đổi. */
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
