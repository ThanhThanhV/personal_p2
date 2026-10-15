package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Set;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Tra cứu yêu cầu kho WMS theo chứng từ nguồn ở service khác")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestRefSearch {

    @Schema(description = "Loại chứng từ nguồn (bắt buộc)", example = "MAINTENANCE_ORDER",
            requiredMode = Schema.RequiredMode.REQUIRED)
    String refType;

    @Schema(description = "Danh sách ID chứng từ nguồn; bỏ trống để lấy tất cả của loại chứng từ")
    Set<Long> refIds;

    @Schema(description = "Loại yêu cầu kho; bỏ trống để lấy tất cả (REQ-GR: nhập kho, REQ-GI: xuất kho)",
            example = "REQ-GI")
    String type;
}
