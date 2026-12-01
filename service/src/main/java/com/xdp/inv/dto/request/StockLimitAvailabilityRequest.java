package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Set;
import lombok.Data;

@Data
@Schema(description = "Tra tồn kèm ngưỡng hiện tại. Các mã trong một danh sách kết hợp OR; các chiều kết hợp AND.")
public class StockLimitAvailabilityRequest {
    @Schema(description = "Bắt buộc từ 1 đến 500 mã hàng hóa", example = "[\"VT001\",\"VT002\"]")
    private Set<String> itemCodes;

    @Schema(description = "Tối đa 500 mã site; bỏ trống để lấy tất cả site")
    private Set<String> siteCodes;

    @Schema(description = "Tối đa 500 mã kho; bỏ trống để lấy tất cả kho")
    private Set<String> warehouseCodes;

    @Schema(description = "Đầu khoảng ISO-8601 có offset. Tồn cuối kỳ gồm cả số dư trước fromDate; "
            + "chỉ truyền fromDate thì cuối kỳ là thời điểm request.", example = "2026-11-01T00:00:00+07:00")
    private Instant fromDate;

    @Schema(description = "Cuối khoảng exclusive. Không có cả hai ngày: tồn hiện tại. Có ngày: tồn trước toDate. "
            + "Giữ và Min/Max luôn hiện tại, không phải ngưỡng/giữ lịch sử.",
            example = "2026-12-01T00:00:00+07:00")
    private Instant toDate;
}
