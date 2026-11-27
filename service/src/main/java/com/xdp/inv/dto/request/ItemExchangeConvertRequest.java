package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.AssertTrue;

import java.math.BigDecimal;

@Schema(name = "ItemExchangeConvertRequest",
        description = "Yêu cầu quy đổi số lượng theo chế độ triển khai. Cần truyền itemId hoặc itemCode.")
@Deprecated(forRemoval = true)
public record ItemExchangeConvertRequest(
        @Schema(description = "ID hàng hóa; được ưu tiên khi truyền đồng thời itemCode", example = "101")
        Long itemId,
        @Schema(description = "Mã hàng hóa", example = "PHONE-A")
        String itemCode,
        @NotBlank
        @Schema(description = "Đơn vị nguồn; hệ thống trim và chuyển uppercase", example = "BOX", requiredMode = Schema.RequiredMode.REQUIRED)
        String fromUnit,
        @NotBlank
        @Schema(description = "Đơn vị đích", example = "EA", requiredMode = Schema.RequiredMode.REQUIRED)
        String toUnit,
        @NotNull
        @DecimalMin(value = "0", inclusive = false)
        @Schema(description = "Số lượng cần quy đổi", example = "2", requiredMode = Schema.RequiredMode.REQUIRED)
        BigDecimal quantity
) {
    @AssertTrue(message = "itemId or itemCode is required")
    @Schema(hidden = true)
    public boolean isItemReferencePresent() {
        return itemId != null || (itemCode != null && !itemCode.isBlank());
    }
}
