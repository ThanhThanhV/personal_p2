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
@Schema(name = "SerialMergeRequest", description = "Ghi nhận nhiều sản phẩm serial đã được gộp thành một sản phẩm serial")
public class SerialMergeRequest {

    @Schema(description = "Tối thiểu hai serial nguồn đã được GI hoặc ADJ-OUT đưa ra khỏi tồn", example = "[\"SERIAL-PART-001\",\"SERIAL-PART-002\"]", requiredMode = Schema.RequiredMode.REQUIRED)
    List<String> sourceSerialCodes;

    @Schema(description = "Serial đích đã được GR hoặc ADJ-IN đưa vào tồn", example = "SERIAL-KIT-001", requiredMode = Schema.RequiredMode.REQUIRED)
    String targetSerialCode;

    @Schema(description = "Mã lệnh gộp dùng để chống ghi nhận lặp", example = "MERGE-2026-0001", requiredMode = Schema.RequiredMode.REQUIRED)
    String referenceCode;

    @Schema(description = "Lý do gộp sản phẩm", example = "Lắp các linh kiện thành một bộ thiết bị")
    String reason;
}
