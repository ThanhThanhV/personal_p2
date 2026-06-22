package com.xdp.inv.dto.request;


import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

@Data
@AllArgsConstructor
@Builder
public class ItemCostRequest {

    @Schema(description = "ID vật tư / hàng hóa")
    public Long itemId;
    @Schema(description = "Giá tiêu chuẩn")
    public Double standardCost;

}
