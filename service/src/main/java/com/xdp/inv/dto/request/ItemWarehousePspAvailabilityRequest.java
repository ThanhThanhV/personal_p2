package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.Instant;
import java.util.Set;

@Data
@Schema(description = "Tra cứu tồn phục vụ điều động sản xuất PSP, không phân trang. "
        + "Phải có cả danh sách mã nhà máy và hàng hóa; thiếu một danh sách thì trả rỗng.")
public class ItemWarehousePspAvailabilityRequest {

    @Schema(description = "Mã nhà máy, tối đa 500 mã không rỗng; null/rỗng thì không truy vấn tồn")
    private Set<String> siteCodes;

    @Schema(description = "Mã hàng hóa, tối đa 500 mã không rỗng; null/rỗng thì không truy vấn tồn")
    private Set<String> itemCodes;

    @Schema(description = "Đầu khoảng inclusive, Instant ISO-8601. Có ngày: tồn lũy kế trước toDate, "
            + "gồm số dư trước fromDate và biến động [fromDate,toDate). Giữ luôn là hiện tại.",
            example = "2026-10-01T00:00:00+07:00")
    private Instant fromDate;

    @Schema(description = "Cuối khoảng exclusive, Instant ISO-8601. Chỉ fromDate: cuối là thời điểm request; "
            + "chỉ toDate: tính từ đầu lịch sử. Không có ngày: tồn hiện tại. fromDate phải nhỏ hơn toDate.",
            example = "2026-11-01T00:00:00+07:00")
    private Instant toDate;
}
