package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "SerialReplacementRequest", description = "Thông tin đổi serial hoặc thay thế thiết bị theo tỷ lệ 1-1")
public class SerialReplacementRequest {

    @Schema(description = "Mã nội bộ hoặc mã nhà cung cấp của serial đang có trong kho", example = "SUP-IMEI-0001", requiredMode = Schema.RequiredMode.REQUIRED)
    String sourceSerialCode;

    @Schema(description = "Mã vật lý của thiết bị thay thế; để trống nếu thiết bị mới chỉ dùng mã hệ thống", example = "SUP-IMEI-0099")
    String replacementSupplierSerialCode;

    @Schema(description = "Mã yêu cầu/bảo hành dùng để chống ghi nhận lặp", example = "RMA-2026-0001", requiredMode = Schema.RequiredMode.REQUIRED)
    String referenceCode;

    @Schema(description = "Lý do thay thế", example = "Thiết bị lỗi phần cứng")
    String reason;
}
