package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "SerialTransformationResponse", description = "Kết quả ghi nhận đổi, tách hoặc gộp serial")
public class SerialTransformationResponse {

    @Schema(description = "ID nhóm biến đổi")
    Long transformationId;

    @Schema(description = "Loại biến đổi", allowableValues = {"REPLACE", "SPLIT", "MERGE"})
    String transformationType;

    @Schema(description = "Mã tham chiếu nghiệp vụ")
    String referenceCode;

    @Schema(description = "Danh sách mã serial nội bộ nguồn")
    List<String> sourceSerialCodes;

    @Schema(description = "Danh sách mã serial nội bộ đích")
    List<String> targetSerialCodes;
}
