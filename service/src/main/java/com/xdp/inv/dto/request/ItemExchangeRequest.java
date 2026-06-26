package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.ItemExchange;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemExchangeRequest {
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "From unit")
    private String fromUnit;
    @NotBlank
    @Schema(description = "To unit")
    private String toUnit;
    @Schema(description = "Tỷ lệ/tỷ giá")
    private Double rate;

    public static ItemExchangeRequest of(ItemExchange item) {
        return ItemExchangeRequest.builder().itemCode(item.getItemCode()).fromUnit(item.getFromUnit()).toUnit(item.getToUnit()).rate(item.getRate()).build();
    }
}


