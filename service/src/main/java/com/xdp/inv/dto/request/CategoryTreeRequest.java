package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Deprecated(forRemoval = true)
public class CategoryTreeRequest {

    @Schema(description = "Tìm theo mã hoặc tên; để trống để lấy toàn bộ danh mục", example = "leaf")
    private String keyword;

    @Schema(description = "Trạng thái nút cần tìm; -1 hoặc null là mọi trạng thái. Luôn giữ các cấp cha dù khác trạng thái",
            defaultValue = "-1")
    private Integer status = -1;
}
