package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

/** Điều kiện tìm kiếm quy cách đóng gói. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ItemPackagingSearch", description = "Bộ lọc tìm kiếm quy cách đóng gói")
@Deprecated(forRemoval = true)
public class ItemPackagingSearch {

    @Schema(description = "Từ khóa tìm theo code, itemCode, UOM hoặc barcode")
    String keyword;

    @Schema(description = "Mã vật tư")
    String itemCode;

    @Schema(description = "Đơn vị tính")
    String uom;

    @Schema(description = "Loại cấp đóng gói")
    String packagingType;

    @Schema(description = "Trạng thái bản ghi")
    Integer status;
}
