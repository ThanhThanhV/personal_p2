package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Data
@Schema(description = "Toàn bộ tồn theo nhà máy/hàng hóa và tổng từng nhà máy trong cùng snapshot; không phân trang")
public class ItemWarehousePspAvailabilityResponse {

    @Schema(description = "Số dòng chi tiết nhà máy/hàng hóa/đơn vị trả về")
    private long totalElements;

    @Schema(description = "Đầy đủ các dòng chi tiết, sắp ổn định theo nhà máy/hàng hóa/đơn vị")
    private List<ItemWarehousePspAvailabilityRow> content = List.of();

    @Schema(description = "Tổng các hàng hóa được chọn theo nhà máy và đơn vị, tính từ cùng danh sách chi tiết")
    private List<ItemWarehousePspAvailabilityTotal> totalsBySite = List.of();
}
