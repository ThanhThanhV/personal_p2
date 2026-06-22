package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Ty le quy doi
public class InfoExchangeDTO {

    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Builder.Default
    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    double available = 0.0;

    @Builder.Default
    @Schema(description = "Tổng số lượng")
    double totalQuantity = 0.0;

    @Schema(description = "Tỷ lệ/tỷ giá")
    Double rate;

    @Builder.Default
    @JsonProperty("isBase")
    @Schema(description = "Is base")
    boolean isBase = false;

}
