package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Giữ contract lưu dòng cũ, bổ sung cảnh báo độc lập với map lỗi.
 */
@Getter
@NoArgsConstructor(force = true)
@Schema(description = "Phản hồi kết quả xử lý chứng từ kèm thông tin kiểm tra tồn kho Min/Max")
public class StockLimitInfoResponse extends InfoResponse {
    @Schema(description = "Kết quả kiểm tra Min/Max (chế độ và danh sách vi phạm)")
    private final StockLimitResult stockLimit;

    public StockLimitInfoResponse(StockLimitResult stockLimit) {
        this.stockLimit = stockLimit;
    }
}
