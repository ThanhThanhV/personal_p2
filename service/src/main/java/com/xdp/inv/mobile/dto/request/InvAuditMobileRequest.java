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

    @Schema(description = "ID kho hàng; ưu tiên ID, nếu gửi thêm mã thì phải khớp")
    Long warehouseId;

    @Schema(description = "ID vị trí kiểm kê; bắt buộc khi nhà máy dùng vị trí, phải là vị trí lá đúng kho và cấp kho")
    Long locationId;

    @Schema(description = "Mã vị trí kiểm kê; dùng khi thiếu ID, nếu gửi cả hai thì phải khớp")
    String locationCode;

    @Schema(description = "ID nhà máy / chi nhánh; ưu tiên ID, nếu gửi thêm mã thì phải khớp")
    Long siteId;

    @Schema(description = "Mã nhà máy")
    String siteCode;

    @Schema(description = "Mã kho")
    String warehouseCode;

    @Schema(description = "Purpose")
    String purpose;

    @Schema(description = "Involves")
    Map<String, Map<String, Map<String, Object>>> involves;
}
