package com.xdp.inv.migrate.dto.text;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Value;

import java.util.List;

@Value
@Builder
@Schema(name = "TextSanitizationScanResponse",
        description = "Kết quả một trang quét read-only. Dùng nextAfterId để tiếp tục cho đến khi completed=true.")
public class TextSanitizationScanResponse {

    @Schema(description = "Bảng đã quét", example = "item")
    String tableName;

    @Schema(description = "Các cột đã quét", example = "[\"name\", \"description\"]")
    List<String> columns;

    @Schema(description = "Số dòng thực tế được đọc trong trang này", example = "100", minimum = "0")
    int scannedRows;

    @Schema(description = "Số dòng có ít nhất một ô lỗi", example = "3", minimum = "0")
    int matchedRows;

    @Schema(description = "Tổng số ô lỗi; một dòng có thể lỗi ở nhiều cột", example = "4", minimum = "0")
    int matchedCells;

    @Schema(description = "Kích thước trang được áp dụng", example = "100", minimum = "1", maximum = "200")
    int batchSize;

    @Schema(description = "Chế độ quét phụ thuộc việc request có truyền ids",
            allowableValues = {"KEYSET_PAGE", "ID_FILTERED_KEYSET_PAGE"}, example = "KEYSET_PAGE")
    String scanMode;

    @Schema(description = "ID cuối của trang hiện tại; truyền vào afterId để lấy trang kế tiếp", example = "10500",
            nullable = true)
    Long nextAfterId;

    @Schema(description = "True nếu còn khả năng có trang tiếp theo", example = "true")
    boolean hasMore;

    @Schema(description = "True khi đã đọc hết phạm vi của request hiện tại", example = "false")
    boolean completed;

    @Schema(description = "Hướng dẫn tiếp tục dựa trên trạng thái trang", example = "Gọi lại API scan với afterId=nextAfterId")
    String continuation;

    @Schema(description = "Danh sách ô lỗi và preview trước/sau; rỗng nếu trang không có lỗi")
    List<TextSanitizationIssue> issues;
}
