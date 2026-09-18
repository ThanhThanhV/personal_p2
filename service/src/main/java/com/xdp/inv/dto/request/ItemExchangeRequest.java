package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.ItemExchange;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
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

    @Schema(description = "Internal item ID used to create or update the conversion rule; takes priority over itemCode when both are provided")
    Long itemId;

    @Schema(description = "From unit")
    @NotBlank
    String fromUnit;

    @NotBlank
    @Schema(description = "To unit")
    String toUnit;

    @Schema(description = "Tỷ lệ/tỷ giá")
    @NotNull
    @DecimalMin(value = "0", inclusive = false)
    BigDecimal rate;

    @DecimalMin(value = "0", inclusive = false)
    @Schema(description = "Bước số lượng được phép nhập", example = "1")
    BigDecimal quantityStep;

    @Schema(description = "Khóa")
    Boolean lock;

    public static ItemExchangeRequest of(ItemExchange item, String itemCode) {
        return ItemExchangeRequest.builder()
                .itemId(item.getItemId())
                .itemCode(itemCode)
                .fromUnit(item.getFromUnit())
                .toUnit(item.getToUnit())
                .rate(item.getRate())
                .quantityStep(item.getQuantityStep())
                .lock(item.getLock())
                .build();
    }

}


