package com.xdp.inv.mobile.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAuditMobileRequest {

    Long id;

    String code;

    @Schema(description = "From ngày")
    Instant fromDate;

    @Schema(description = "To ngày")
    Instant toDate;

    @Schema(description = "Kỳ kiểm kê")
    String period;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Deprecated
    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Deprecated
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Purpose")
    String purpose;

    @Schema(description = "Involves")
    Map<String, Map<String, Map<String, Object>>> involves;
}
