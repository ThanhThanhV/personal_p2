package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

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

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Deprecated
    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Deprecated
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Builder.Default
    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    BigDecimal available = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Tổng số lượng")
    BigDecimal totalQuantity = BigDecimal.ZERO;

    @Schema(description = "Tỷ lệ/tỷ giá")
    BigDecimal rate;

    @Builder.Default
    @JsonProperty("isBase")
    @Schema(description = "Is base")
    Boolean base = false;

}
