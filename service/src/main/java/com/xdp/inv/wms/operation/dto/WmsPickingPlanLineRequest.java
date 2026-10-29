package com.xdp.inv.wms.operation.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@Schema(description = "Một vị trí vật lý được chọn để lấy hàng cho dòng REQ-GI")
public class WmsPickingPlanLineRequest {

    @Schema(description = "ID dòng REQ-GI trả bởi available-picking", example = "70001", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long requestLineId;

    @Schema(description = "ID vị trí nguồn trả trong locationOptions; chỉ cần truyền ID hoặc mã vị trí", example = "50001")
    private Long fromLocationId;

    @Schema(description = "Mã vị trí nguồn trả trong locationOptions; backend sẽ resolve và lưu fromLocationId", example = "LOC-ZONE-A-RACK-01-BIN-03")
    private String fromLocationCode;

    @Schema(description = "ID lô tại vị trí nguồn trả trong locationOptions", example = "40001", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long lotId;

    @Schema(description = "Nguồn tồn của dòng tham chiếu; backend kiểm tra lại trong snapshot tồn",
            allowableValues = {"ITEM_LOCATION", "OFFICIAL_STOCK"})
    private String stockSource;

    @Schema(description = "Số lượng cần lấy tại vị trí này", example = "40.000", requiredMode = Schema.RequiredMode.REQUIRED)
    private BigDecimal quantity;
}
