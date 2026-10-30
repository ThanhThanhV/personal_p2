package com.xdp.scm_inv.sdk.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Data
@Schema(description = "Trang tồn, giữ và khả dụng theo cùng một cấu trúc khi có hoặc không có ngày. "
        + "Không bao gồm item_location WMS.")
public class ItemWarehouseAvailabilityResponse {

    @Schema(description = "Trang từ 0")
    private int page;

    @Schema(description = "Kích thước trang")
    private int size;

    @Schema(description = "Tổng bucket khớp bộ lọc, kể cả khi trang yêu cầu rỗng")
    private long totalElements;

    @Schema(description = "Các bucket, sắp theo item/site/warehouse/location/locationType ổn định")
    private List<ItemWarehouseAvailabilityRow> content = List.of();
}
