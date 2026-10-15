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
    @Schema(description = "Chỉ kiểm tra, không cập nhật DB", defaultValue = "false")
    private Boolean check = false;

    @Builder.Default
    @Schema(description = "true: dùng bảng gốc; false: dùng bảng làm việc *_migrate", defaultValue = "false")
    private Boolean useProd = false;

    @Schema(description = "Nhãn tương thích payload cũ, không chọn bảng; chỉ useProd=true mới dùng bảng gốc", example = "migrate")
    private String targetTable;

    @Builder.Default
    @Schema(description = "Tái tạo lịch sử từ chứng từ", defaultValue = "false")
    private Boolean rebuildFromHeader = false;

    @Schema(description = "Ngưỡng chênh lệch WAC", defaultValue = "0.000001")
    private BigDecimal differenceTolerance;

    @Schema(description = "Số history lệch tối đa trả về cho mỗi item/site")
    private Integer maxDifferenceDetails;
}
