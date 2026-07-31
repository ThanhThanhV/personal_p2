package com.xdp.inv.wms.request.dto;

import com.xdp.inv.wms.request.model.WmsOutboundVariance;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Đề nghị chênh lệch xuất kho theo fulfillment")
public class WmsOutboundVarianceDTO {

    @Schema(description = "ID đề nghị variance")
    Long id;

    @Schema(description = "ID REQ-GI")
    Long requestHeaderId;

    @Schema(description = "ID dòng REQ-GI")
    Long requestLineId;

    @Schema(description = "ID fulfillment liên kết REQ-GI với GI")
    Long fulfillmentId;

    @Schema(description = "ID phiếu GI")
    Long invHeaderId;

    @Schema(description = "ID dòng GI")
    Long invTransactionId;

    @Schema(description = "Số lượng claim trước điều chỉnh")
    BigDecimal previousClaimedQuantity;

    @Schema(description = "Số lượng dự kiến xuất sau điều chỉnh")
    BigDecimal requestedIssueQuantity;

    @Schema(description = "Chênh lệch = dự kiến mới - claim cũ")
    BigDecimal varianceQuantity;

    @Schema(description = "Lý do chênh lệch")
    String reason;

    @Schema(description = "Trạng thái", allowableValues = {"PENDING", "APPROVED", "REJECTED"})
    String state;

    @Schema(description = "Ghi chú khi duyệt hoặc từ chối")
    String decisionReason;

    @Schema(description = "Người quyết định")
    String decidedBy;

    @Schema(description = "Thời điểm quyết định")
    Instant decidedAt;

    public static WmsOutboundVarianceDTO from(WmsOutboundVariance variance) {
        return WmsOutboundVarianceDTO.builder()
                .id(variance.getId())
                .requestHeaderId(variance.getRequestHeaderId())
                .requestLineId(variance.getRequestLineId())
                .fulfillmentId(variance.getFulfillmentId())
                .invHeaderId(variance.getInvHeaderId())
                .invTransactionId(variance.getInvTransactionId())
                .previousClaimedQuantity(variance.getPreviousClaimedQuantity())
                .requestedIssueQuantity(variance.getRequestedIssueQuantity())
                .varianceQuantity(variance.getVarianceQuantity())
                .reason(variance.getReason())
                .state(variance.getState())
                .decisionReason(variance.getDecisionReason())
                .decidedBy(variance.getDecidedBy())
                .decidedAt(variance.getDecidedAt())
                .build();
    }
}
