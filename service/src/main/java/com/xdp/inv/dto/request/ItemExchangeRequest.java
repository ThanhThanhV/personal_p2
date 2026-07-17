package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.ItemExchange;
import jakarta.validation.constraints.NotBlank;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemExchangeRequest {

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "From unit")
    String fromUnit;

    @NotBlank
    @Schema(description = "To unit")
    String toUnit;

    @Schema(description = "Tỷ lệ/tỷ giá")
    BigDecimal rate;

    @Schema(description = "Khóa")
    Boolean lock;

    public static ItemExchangeRequest of(ItemExchange item, String itemCode) {
        return ItemExchangeRequest.builder()
                .itemCode(itemCode)
                .fromUnit(item.getFromUnit())
                .toUnit(item.getToUnit())
                .rate(item.getRate())
                .lock(item.getLock())
                .build();
    }

}


