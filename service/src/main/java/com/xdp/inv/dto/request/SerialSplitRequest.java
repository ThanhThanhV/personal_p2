package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "SerialSplitRequest", description = "Ghi nhận một sản phẩm serial đã được tách thành nhiều sản phẩm serial")
public class SerialSplitRequest {

    @Schema(description = "Serial nguồn đã được GI hoặc ADJ-OUT đưa ra khỏi tồn", example = "SERIAL-PARENT-001", requiredMode = Schema.RequiredMode.REQUIRED)
    String sourceSerialCode;

    @Schema(description = "Tối thiểu hai serial đích đã được GR hoặc ADJ-IN đưa vào tồn", example = "[\"SERIAL-CHILD-001\",\"SERIAL-CHILD-002\"]", requiredMode = Schema.RequiredMode.REQUIRED)
    List<String> targetSerialCodes;

    @Schema(description = "Mã lệnh tách dùng để chống ghi nhận lặp", example = "SPLIT-2026-0001", requiredMode = Schema.RequiredMode.REQUIRED)
    String referenceCode;

    @Schema(description = "Lý do tách sản phẩm", example = "Tách bộ thiết bị thành hai linh kiện quản lý độc lập")
    String reason;
}
