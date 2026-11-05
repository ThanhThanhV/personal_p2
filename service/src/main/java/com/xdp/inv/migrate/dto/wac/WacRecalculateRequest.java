package com.xdp.inv.migrate.dto.wac;

import com.xdp.inv.migrate.dto.common.MigrationKeyRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Request quét và tính lại giá trung bình WAC")
public class WacRecalculateRequest extends MigrationKeyRequest {

    @Schema(description = "Danh sách ID site cần tính lại")
    private List<Long> siteIds;

    @Schema(description = "Danh sách ID item cần tính lại")
    private List<Long> itemIds;

    @Schema(description = "Các cặp item/site chính xác cần tính")
    private List<ItemSiteTarget> targets;

    @Schema(description = "Các cặp dữ liệu cần dựng: ITEM_SITE, ITEM_WAREHOUSE, LOT")
    private List<String> rebuildPairs;

    @Schema(description = "Danh sách tháng chứng từ yyyy-MM")
    private List<String> months;

    @Builder.Default
    @Schema(description = "Chỉ kiểm tra. Với rebuildFromHeader=true: dựng/replay workspace như chạy thật rồi rollback "
            + "savepoint; không commit dữ liệu thử. Cấu trúc migrate thiếu được chuẩn bị riêng.", defaultValue = "false")
    private Boolean check = false;

    @Builder.Default
    @Schema(description = "true: dùng bảng gốc; false: dùng bảng làm việc migrate_*", defaultValue = "false")
    private Boolean useProd = false;

    @Schema(description = "v2 và migrate đều chọn migrate_*, kể cả payload cũ còn useProd=true", example = "migrate")
    private String targetTable;

    @Builder.Default
    @Schema(description = "Tái tạo đầy đủ từ chứng từ đã duyệt. Check và chạy thật dùng cùng pipeline; "
            + "check-differences luôn rollback dù payload check=false.", defaultValue = "false")
    private Boolean rebuildFromHeader = false;

    @Schema(description = "Ngưỡng chênh lệch WAC", defaultValue = "0.000001")
    private BigDecimal differenceTolerance;

    @Schema(description = "Số history lệch tối đa trả về cho mỗi item/site")
    private Integer maxDifferenceDetails;

    public void normalizeTargetTable() {
        if (Boolean.TRUE.equals(rebuildFromHeader)) {
            targetTable = "migrate";
            useProd = false;
            rebuildPairs = List.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT");
        }
        String target = targetTable == null ? "" : targetTable.trim().toLowerCase(Locale.ROOT);
        if ("v2".equals(target) || "migrate".equals(target)) {
            targetTable = "migrate";
            useProd = false;
        }
    }
}
