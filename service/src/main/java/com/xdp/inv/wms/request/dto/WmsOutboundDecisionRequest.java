package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Quyết định duyệt hoặc từ chối amendment/variance outbound")
public class WmsOutboundDecisionRequest {

    @Schema(
            description = "true để duyệt, false để từ chối",
            example = "true",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    Boolean approved;

    @Schema(description = "Lý do hoặc ghi chú quyết định")
    String reason;
}
