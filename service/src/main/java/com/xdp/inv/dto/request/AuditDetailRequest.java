package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Set;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Chọn lô đưa vào phiếu kiểm kê. Cùng hàng/site/kho/vị trí chỉ một chi tiết kể cả khác lô; "
        + "chọn lại chính lô đã có là retry, không tạo thêm dòng.")
public class AuditDetailRequest {

    @Schema(description = "Chọn toàn bộ lô đúng phạm vi đầu phiếu. Vẫn kiểm trùng bucket trên cả tập chọn; "
            + "không tự gộp lô để bỏ qua lỗi.", defaultValue = "false")
    private boolean allWarehouse;

    @Schema(description = "Mã kho hàng")
    private String warehouseCode;

    @Schema(description = "ID Kiểm kê")
    private Long auditId;

    @Schema(description = "Mã lô cần chọn; bắt buộc không rỗng khi allWarehouse=false, đúng phạm vi phiếu. "
            + "Khác mã lô nhưng cùng hàng/site/kho/vị trí vẫn bị chặn.", example = "[\"LOT-001\"]")
    private Set<String> lots;
}
