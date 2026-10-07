package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Map;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
@Schema(name = "LotAvailableResponse", description = "Tổng hợp số lượng khả dụng của lô theo các khóa tra cứu")
public class LotAvailableResponse {

    @Builder.Default
    @Schema(description = "Số lượng khả dụng theo mã lô", example = "{\"LOT-001\": 10.000000}")
    Map<String, BigDecimal> lotAvailableByMap = Collections.emptyMap();

    @Builder.Default
    @Schema(description = "Số lượng khả dụng theo khóa tổng hợp của lô", example = "{\"ITEM-001|WH-01|LOT-001\": 10.000000}")
    Map<String, BigDecimal> lotAvailableKeyByMap = Collections.emptyMap();

}
