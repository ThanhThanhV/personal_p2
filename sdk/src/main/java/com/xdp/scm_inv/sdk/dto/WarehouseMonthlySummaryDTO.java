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
@Schema(description = "Phát sinh số lượng và giá trị của một hàng hóa tại một kho/vị trí")
public class WarehouseMonthlySummaryDTO {

    @Schema(description = "ID nhà máy/chi nhánh") Long siteId;
    @Schema(description = "ID kho") Long warehouseId;
    @Schema(description = "ID vị trí; null là tồn trực tiếp tại kho") Long locationId;
    @Schema(description = "Loại bucket tồn: warehouse hoặc loại vị trí") String locationType;
    @Schema(description = "ID hàng hóa") Long itemId;
    @Schema(description = "Đơn vị cơ sở") String unit;

    @Builder.Default
    @Schema(description = "Tổng số lượng tăng trong kỳ")
    BigDecimal importQty = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Số lượng giảm được định giá theo bình quân tháng")
    BigDecimal exportQty = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Số lượng giảm phải giữ giá lô/chứng từ gốc, ví dụ GI-RET hoặc hàng FIFO/LOT")
    BigDecimal fixedExportQty = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Tổng giá trị tăng trong kỳ")
    BigDecimal importAmount = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Giá trị giảm được định giá theo bình quân tháng")
    BigDecimal exportAmount = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Giá trị giảm giữ nguyên theo lô/chứng từ gốc")
    BigDecimal fixedExportAmount = BigDecimal.ZERO;
}
