package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.AssertTrue;

import java.math.BigDecimal;

@Schema(name = "ItemExchangeConvertAllRequest",
        description = "Yêu cầu tính tất cả đơn vị có thể đi tới theo chế độ quy đổi được cấu hình.")
@Deprecated(forRemoval = true)
public record ItemExchangeConvertAllRequest(
        @Schema(description = "ID hàng hóa; được ưu tiên khi truyền đồng thời itemCode", example = "101")
        Long itemId,
        @Schema(description = "Mã hàng hóa", example = "PHONE-A")
        String itemCode,
        @Schema(description = "Đơn vị nguồn; để trống sẽ dùng đơn vị gốc của Item", example = "BOX")
        String fromUnit,
        @NotNull
        @DecimalMin(value = "0", inclusive = false)
        @Schema(description = "Số lượng nguồn", example = "2", requiredMode = Schema.RequiredMode.REQUIRED)
        BigDecimal quantity
) {
    @AssertTrue(message = "itemId or itemCode is required")
    @Schema(hidden = true)
    public boolean isItemReferencePresent() {
        return itemId != null || (itemCode != null && !itemCode.isBlank());
    }
}
