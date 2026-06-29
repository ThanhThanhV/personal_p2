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
// Thong tin Dieu chuyen Giao dich Lo
public class LotTransactionTransferDTO {

    // Id cua ban ghi dieu chuyen
    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Loại tham chiếu")
    String refType;

    @Schema(description = "Mã tham chiếu")
    String refCode;

    // Nha may dieu chuyen den
    @Deprecated
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    // Kho dieu chuyen den
    @Deprecated
    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    // ID cua Vi tri trong Kho
    @Deprecated
    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    Long locationId;

    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    String locationCode;

    // Loai cua Vi tri trong Kho
    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

}
