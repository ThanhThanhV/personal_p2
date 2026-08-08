package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Đề nghị xuất thiếu hoặc xuất vượt cho một fulfillment GI")
public class WmsOutboundVarianceRequest {

    @Schema(
            description = "Số lượng GI mong muốn sau điều chỉnh",
            example = "55",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    BigDecimal requestedIssueQuantity;

    @Schema(
            description = "Lý do chênh lệch",
            example = "Thiếu hàng vật lý tại vị trí picking",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    String reason;
}
