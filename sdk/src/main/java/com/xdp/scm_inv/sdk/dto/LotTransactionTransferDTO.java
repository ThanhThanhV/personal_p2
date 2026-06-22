package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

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
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    // Kho dieu chuyen den
    @Schema(description = "ID kho hàng")
    Long warehouseId;

    // ID cua Vi tri trong Kho
    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    Long locationId;

    // Loai cua Vi tri trong Kho
    @Schema(description = "Loại vị trí kho")
    String locationType;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Số lượng giao dịch")
    Double quantity;

    @Schema(description = "Đơn giá vốn vật tư")
    Double unitCost;

}
