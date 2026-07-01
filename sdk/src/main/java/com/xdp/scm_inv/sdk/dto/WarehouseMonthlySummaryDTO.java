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

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    String locationCode;

    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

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