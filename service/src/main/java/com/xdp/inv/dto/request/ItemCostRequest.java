package com.xdp.inv.dto.request;


import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

@Data
@AllArgsConstructor
@Builder
public class ItemCostRequest {

    @Schema(description = "Mã vật tư / hàng hóa")
    public String itemCode;
    @Schema(description = "Giá tiêu chuẩn")
    public BigDecimal standardCost;

}
