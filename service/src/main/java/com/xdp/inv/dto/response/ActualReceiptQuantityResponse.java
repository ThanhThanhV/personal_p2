package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.HashMap;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Kết quả tra cứu số lượng nhập kho thực tế")
public class ActualReceiptQuantityResponse {
    @Builder.Default
    @Schema(description = "Map từ invTransactionId -> Số lượng nhập kho thực tế")
    private Map<Long, Double> invQuantities = new HashMap<>();

    @Builder.Default
    @Schema(description = "Map từ grTransactionId -> Số lượng nhập kho thực tế")
    private Map<Long, Double> grQuantities = new HashMap<>();
}
