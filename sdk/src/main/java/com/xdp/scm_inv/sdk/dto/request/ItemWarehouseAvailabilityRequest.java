package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.Instant;
import java.util.Set;

@Data
@Schema(description = "Tra cứu tồn chính thức theo bucket. Bộ lọc null/rỗng là không giới hạn; các bộ lọc kết hợp AND.")
public class ItemWarehouseAvailabilityRequest {

    @Schema(description = "ID hàng trong Inventory, tối đa 500 ID dương; không dùng sentinel -1")
    private Set<Long> itemIds;

    @Schema(description = "ID kho trong Inventory, tối đa 500 ID dương")
    private Set<Long> warehouseIds;

    @Schema(description = "ID site trong Inventory, tối đa 500 ID dương")
    private Set<Long> siteIds;

    @Schema(description = "ID vị trí tồn chính thức, tối đa 500 ID dương; không phải vị trí cất/lấy WMS")
    private Set<Long> locationIds;

    @Schema(description = "Đầu khoảng inclusive, Instant ISO-8601. Có ngày: tính số tồn trước toDate từ history, "
            + "gồm cả số dư trước fromDate. Không có cả hai ngày: đọc tồn hiện tại. Giữ luôn là hiện tại.",
            example = "2026-10-01T00:00:00+07:00")
    private Instant fromDate;

    @Schema(description = "Cuối khoảng exclusive, Instant ISO-8601. Chỉ fromDate: mặc định thời điểm request. "
            + "fromDate phải nhỏ hơn toDate. Khả dụng = tồn theo ngày - giữ hiện tại.",
            example = "2026-11-01T00:00:00+07:00")
    private Instant toDate;

    @Schema(description = "Trang từ 0", defaultValue = "0", minimum = "0")
    private int page;

    @Schema(description = "Số bucket/trang, 1–200", defaultValue = "50", minimum = "1", maximum = "200")
    private int size = 50;
}
