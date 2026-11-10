package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(
        name = "WmsTransactionRefConfigDTO",
        description = "Cấu hình chức năng tham chiếu chứng từ nguồn theo loại giao dịch kho"
)
public class WmsTransactionRefConfigDTO {

    @Schema(title = "ID bản ghi cấu hình")
    Long id;

    @Schema(title = "ID profile cấu hình WMS (bảng config)", requiredMode = Schema.RequiredMode.REQUIRED)
    Long wmsConfigId;

    @Schema(title = "Loại danh mục chức năng (EXPORT: Xuất kho, IMPORT: Nhập kho)", requiredMode = Schema.RequiredMode.REQUIRED)
    String categoryType;

    @Schema(title = "Mã loại giao dịch", requiredMode = Schema.RequiredMode.REQUIRED)
    String transCode;

    @Schema(title = "Tên loại giao dịch")
    String transName;

    @Schema(title = "Danh sách các mã nguồn được phép kéo (DO, REQ_GI, PICKING, MRP...)")
    List<String> refSources;

    public static List<String> parseSources(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
    }

    public static String joinSources(List<String> list) {
        if (list == null || list.isEmpty()) {
            return "";
        }
        return list.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .collect(Collectors.joining(","));
    }
}

