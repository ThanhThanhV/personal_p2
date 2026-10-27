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
@Schema(description = "Request đồng bộ các cặp bảng tồn kho từ *_migrate sang bảng gốc")
public class InventoryV2MergeRequest extends MigrationKeyRequest {

    @Schema(description = "Các cặp bảng cần đồng bộ: ITEM_SITE, ITEM_WAREHOUSE, LOT")
    private List<String> pairs;

    @Builder.Default
    @Schema(description = "Chỉ thống kê, không ghi bảng gốc", defaultValue = "true")
    private Boolean check = true;

    @Builder.Default
    @Schema(description = "Cho phép xóa dữ liệu company trong bảng gốc khi nguồn *_migrate rỗng", defaultValue = "false")
    private Boolean allowEmptySource = false;
}
