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
@Schema(description = "Tra cứu giao dịch xuất/nhập kho đã ghi sổ theo yêu cầu kho WMS")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestTransactionSearch {

    @Schema(description = "Danh sách ID yêu cầu kho (REQ-GI, REQ-GR)", requiredMode = Schema.RequiredMode.REQUIRED)
    Set<Long> requestIds;
}
