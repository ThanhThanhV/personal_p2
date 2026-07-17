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

    @Schema(description = "ID vật tư / hàng hóa nhận")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa nhận")
    String itemCode;

    @Schema(description = "ID lô nhận; bằng 0 khi chưa có lô tương ứng")
    Long lotId;

    @Schema(description = "Mã lô nhận")
    String lotCode;

    @Schema(description = "ID nhà máy / chi nhánh nhận")
    Long siteId;

    // Nha may dieu chuyen den
    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "ID kho hàng nhận")
    Long warehouseId;

    // Kho dieu chuyen den
    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Schema(description = "ID vị trí kho nhận; null khi nhận trực tiếp tại kho")
    Long locationId;

    // ID cua Vi tri trong Kho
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

    @Schema(description = "Tên nhà máy / chi nhánh nhận")
    String siteName;

    @Schema(description = "Tên kho hàng nhận")
    String warehouseName;

    @Schema(description = "Tên vị trí kho nhận")
    String locationName;

}
