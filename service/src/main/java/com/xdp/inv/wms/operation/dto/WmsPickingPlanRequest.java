package com.xdp.inv.wms.operation.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@Schema(description = "Phương án phân bổ vị trí khi tạo phiếu lấy hàng từ REQ-GI")
public class WmsPickingPlanRequest {

    @Schema(description = "Các vị trí người dùng chọn; không truyền body để backend tự phân bổ toàn bộ lượng còn lại")
    private List<WmsPickingPlanLineRequest> lines;
}
