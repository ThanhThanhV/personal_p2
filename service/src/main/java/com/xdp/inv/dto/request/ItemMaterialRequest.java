package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/**
 * 1 dòng nguyên vật liệu trong định mức của 1 hàng hóa.
 */
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemMaterialRequest {

    @NotNull
    @Schema(description = "Mã hàng (nguyên vật liệu) - chọn từ danh mục hàng hóa")
    Long materialItemId;

    @NotNull
    @Schema(description = "Số lượng")
    BigDecimal quantity;

    @Schema(description = "Tỷ lệ (%)")
    BigDecimal ratio;

}
