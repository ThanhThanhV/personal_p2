package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Schema(description = "Dòng tồn khớp bộ lọc, bổ sung Min/Max hiện tại của Item tại MD. Không đánh giá ngưỡng.")
public class StockLimitAvailabilityRow extends ItemWarehouseAvailabilityRow {
    @Schema(description = "Min hiện tại; null nếu chưa khai báo", nullable = true)
    private Integer minOnHand;

    @Schema(description = "Max hiện tại; null nếu chưa khai báo", nullable = true)
    private Integer maxOnHand;

    @Schema(description = "Đơn vị gốc của Min/Max tại MD")
    private String minMaxUnit;
}
