package com.xdp.inv.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ItemWithCategoryInfo<T> {
    @Schema(description = "Vật tư/hàng hóa")
    private T item;
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    private String code;
    @Schema(description = "Category thông tin")
    private CategoryInfo categoryInfo;
}
