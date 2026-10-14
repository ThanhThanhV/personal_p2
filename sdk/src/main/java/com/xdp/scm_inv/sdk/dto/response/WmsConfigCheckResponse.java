package com.xdp.scm_inv.sdk.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "WmsConfigCheckResponse", description = "Cấu hình WMS hiện tại theo ba tầng nghiệp vụ độc lập")
public class WmsConfigCheckResponse {

    @Schema(description = "Quản lý yêu cầu kho: trạng thái từ enableRequestPlanning và các loại yêu cầu")
    WmsConfigLayerResponse requestPlanning;

    @Schema(description = "Giữ và phân bổ tồn kho: trạng thái từ enableAllocation. types dùng mã request REQ-GI/REQ-TRANSFER, không phải mã ledger allocation.")
    WmsConfigLayerResponse allocation;

    @Schema(description = "Vận hành kho theo vị trí: trạng thái từ enableWarehouseLogistics và các loại tác vụ. Mã type gửi vào field taskType của API tác vụ.")
    WmsConfigLayerResponse warehouseLogistics;
}
