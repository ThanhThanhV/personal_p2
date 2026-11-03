package com.xdp.inv.dto.response;

import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest.ModeSum;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Data
@Schema(description = "Danh sách tồn đầy đủ và phần tổng theo modeSum")
public class ItemWarehouseAvailabilityListResponse {

    @Schema(description = "Cách nhóm summary đã áp dụng")
    private ModeSum modeSum = ModeSum.SITE;

    @Schema(description = "Số dòng chi tiết trả về")
    private long totalElements;

    @Schema(description = "Chi tiết theo nhà máy, hàng hóa, kho và vị trí tồn chính thức")
    private List<ItemWarehouseAvailabilityRow> content = List.of();

    @Schema(description = "Tổng theo modeSum và đơn vị, tính từ toàn bộ content")
    private List<ItemWarehouseAvailabilitySummary> summary = List.of();
}
