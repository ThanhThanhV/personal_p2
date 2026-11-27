package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(name = "ItemExchangeConvertResponse", description = "Kết quả quy đổi số lượng giữa hai đơn vị")
@Deprecated(forRemoval = true)
public record ItemExchangeConvertResponse(
        @Schema(description = "ID hàng hóa nếu request dùng itemId", example = "101") Long itemId,
        @Schema(description = "Mã hàng hóa", example = "PHONE-A") String itemCode,
        @Schema(description = "Đơn vị nguồn đã gửi", example = "BOX") String fromUnit,
        @Schema(description = "Đơn vị đích đã gửi", example = "EA") String toUnit,
        @Schema(description = "Số lượng ban đầu", example = "2") BigDecimal originalQuantity,
        @Schema(description = "Số lượng sau quy đổi", example = "20") BigDecimal convertedQuantity
) {
}
