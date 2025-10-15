package com.xdp.inv.dto.request;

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
    private Long itemId;
    private String fromUnit;
    @NotBlank
    private String toUnit;
    private Double rate;

    public static ItemExchangeRequest of(ItemExchange item) {
        return ItemExchangeRequest.builder().fromUnit(item.getFromUnit()).toUnit(item.getToUnit()).rate(item.getRate()).build();
    }
}


