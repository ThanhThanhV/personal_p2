package com.xdp.inv.migrate.dto.gr;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Request DTO cho nghiệp vụ quét lô hàng đã dùng")
public class GrUsedLotScanRequest {

    @Schema(description = "Mã lô hàng cần quét", example = "LOT-2026-0001")
    private String lotCode;

    @Schema(description = "Mã sản phẩm cần quét", example = "SP0001")
    private String itemCode;

    @Schema(description = "Mã phiếu gốc", example = "GR-2026-0001")
    private String headerCode;
}
