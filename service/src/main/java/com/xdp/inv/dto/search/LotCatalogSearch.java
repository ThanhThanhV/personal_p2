package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** Bộ lọc tìm kiếm danh mục lô thủ công. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotCatalogSearch {

    @Schema(description = "Từ khóa tìm gần đúng theo mã hoặc tên lô", example = "LOT-2026")
    private String keyword;

    @Min(0)
    @Max(1)
    @Schema(description = "Một trạng thái để tương thích bộ lọc đơn: 1 hoạt động, 0 ngừng sử dụng",
            example = "1")
    private Integer status;

    @Schema(description = "Danh sách trạng thái cần tìm; được hợp nhất và loại trùng với status",
            example = "[1, 0]")
    private List<@Min(0) @Max(1) Integer> statuses;
}
