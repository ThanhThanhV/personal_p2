package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.io.Serializable;
import java.math.BigDecimal;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TransferItem implements Serializable {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Builder.Default
    String type = "UNIT"; // UNIT hoac PERCENT

}
