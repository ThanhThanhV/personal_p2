package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * FE gửi toàn bộ danh sách nguyên vật liệu đang có của 1 hàng hóa khi bấm Lưu.
 * BE tự tính diff: thêm mới, sửa (số lượng/tỷ lệ), xóa mềm (status = 0) dòng bị bỏ, trong 1 transaction.
 */
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemMaterialSaveRequest {

    @Valid
    @Schema(description = "Danh sách nguyên vật liệu")
    List<ItemMaterialRequest> materials;

}
