package com.xdp.inv.dto.response;

import com.xdp.inv.handler.import_data.dto.ImportErrors;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.util.List;

/**
 * Tổng hợp kết quả import Packaging.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "ItemPackagingImportResult", description = "Tổng hợp kết quả import Packaging")
@Deprecated(forRemoval = true)
public class ItemPackagingImportResult {

    @Schema(description = "Tổng số dòng nhận vào")
    int totalCount;

    @Schema(description = "Tổng số dòng hợp lệ")
    int validCount;

    @Schema(description = "Tổng số dòng lỗi")
    int errorCount;

    @Schema(description = "Số dòng đã tạo mới")
    int createdCount;

    @Schema(description = "Số dòng đã cập nhật")
    int updatedCount;

    @Schema(description = "Chỉ kiểm tra, không ghi dữ liệu")
    boolean dryRun;

    @Schema(description = "Một dòng lỗi thì không ghi toàn bộ batch")
    boolean atomic;

    @Schema(description = "Batch đã được ghi vào database")
    boolean persisted;

    @Schema(description = "Kết quả chi tiết theo thứ tự từng dòng")
    List<ItemPackagingImportRowResult> rows;

    @Schema(description = "Lỗi dùng chung định dạng ImportErrors/InfoMessageDTO")
    ImportErrors errors;
}
