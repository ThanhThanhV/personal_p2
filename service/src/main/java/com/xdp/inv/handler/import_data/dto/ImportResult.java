package com.xdp.inv.handler.import_data.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.experimental.FieldDefaults;

@Getter
@Builder
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ImportResult", description = "Kết quả xử lý import dữ liệu")
public class ImportResult {

    @Builder.Default
    @Schema(description = "Toàn bộ dữ liệu import hợp lệ và đã xử lý thành công", example = "true")
    boolean success = false;

    @Schema(description = "Số dòng hoặc serial đã xử lý thành công", example = "2")
    int successCount;

    @Schema(description = "Chi tiết lỗi theo đầu phiếu, dòng giao dịch hoặc dòng import; null khi thành công")
    ImportErrors errors;

    public static ImportResult success(int count) {
        return new ImportResult(true, count, null);
    }

    public static ImportResult errors(int count, ImportErrors errors) {
        return new ImportResult(false, count, errors);
    }

}
