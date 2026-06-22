package com.xdp.scm_inv.sdk.dto;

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
public class WarehouseMonthlySummaryDTO {

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    Long locationId;
    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Builder.Default
    @Schema(description = "Import số lượng")
    BigDecimal importQty = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Export số lượng")
    BigDecimal exportQty = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Import số tiền/giá trị")
    BigDecimal importAmount = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Export số tiền/giá trị")
    BigDecimal exportAmount = BigDecimal.ZERO;

}