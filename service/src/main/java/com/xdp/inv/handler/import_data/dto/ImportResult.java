package com.xdp.inv.handler.import_data.dto;

import com.xdp.inv.dto.response.StockLimitResult;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

@Getter
@Builder
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ImportResult", description = "Kết quả import. Chỉ success=true mới xác nhận toàn batch thành công; "
        + "success=false nghĩa là dữ liệu bị từ chối và transaction ghi bị rollback.")
public class ImportResult {

    @Builder.Default
    @Schema(description = "Toàn bộ dữ liệu import hợp lệ và đã xử lý thành công", example = "true")
    boolean success = false;

    @Schema(description = "Số đối tượng hợp lệ theo API: phiếu kho đếm đầu phiếu, API dòng/serial đếm dòng/serial. "
            + "Khi success=false, đây không phải số đối tượng đã commit.", example = "2")
    int successCount;

    @Schema(description = "Chi tiết lỗi theo khóa nguồn để người dùng sửa và import lại; null khi thành công.",
            nullable = true)
    ImportErrors errors;

    @Setter
    @Schema(description = "Kết quả kiểm tra tồn kho Min/Max (nếu có cảnh báo ở chế độ WARNING)", nullable = true)
    StockLimitResult stockLimit;

    public static ImportResult success(int count) {
        return new ImportResult(true, count, null, null);
    }

    public static ImportResult errors(int count, ImportErrors errors) {
        return new ImportResult(false, count, errors, null);
    }

}
