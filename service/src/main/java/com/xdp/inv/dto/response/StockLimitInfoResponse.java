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
@Schema(description = "Kết quả lưu dòng: cảnh báo WARN độc lập với map lỗi nghiệp vụ")
public class StockLimitInfoResponse extends InfoResponse {
    @Schema(description = "Cảnh báo Min/Max tổng hợp; WARN không đặt error=true")
    private final StockLimitResult stockLimit;

    public StockLimitInfoResponse(StockLimitResult stockLimit) {
        this.stockLimit = stockLimit;
    }
}
