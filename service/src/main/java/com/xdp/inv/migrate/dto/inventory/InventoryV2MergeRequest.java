package com.xdp.inv.migrate.dto.inventory;

import com.xdp.inv.migrate.dto.common.MigrationKeyRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Request đồng bộ các cặp bảng tồn kho từ migrate_* sang bảng gốc")
public class InventoryV2MergeRequest extends MigrationKeyRequest {

    @Schema(description = "Các cặp bảng cần đồng bộ: ITEM_SITE, ITEM_WAREHOUSE, LOT")
    private List<String> pairs;

    @Builder.Default
    @Schema(description = "Kiểm cùng điều kiện với merge thật; kế hoạch tiền được ghi thử rồi rollback. "
            + "Dữ liệu không hợp lệ trả lỗi như check=false; không commit thay đổi bảng gốc", defaultValue = "true")
    private Boolean check = true;

    @Builder.Default
    @Schema(description = "Cho phép xóa dữ liệu company trong bảng gốc khi nguồn migrate_* rỗng", defaultValue = "false")
    private Boolean allowEmptySource = false;

    @Schema(description = "Nhãn tương thích v2 hoặc migrate; nguồn merge luôn là migrate_*", example = "migrate")
    private String targetTable;

    @Schema(description = "Số dòng chi tiết tối đa cho mỗi lỗi đối soát, mặc định 20, tối đa 1000")
    private Integer maxDifferenceDetails;
}
