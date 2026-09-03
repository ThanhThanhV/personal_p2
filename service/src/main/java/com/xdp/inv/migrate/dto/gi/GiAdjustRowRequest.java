package com.xdp.inv.migrate.dto.gi;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Chi tiết dòng cần điều chỉnh hoặc xóa của phiếu GI")
public class GiAdjustRowRequest {

    @Schema(description = "ID dòng giao dịch trong inv_transaction", example = "102930491023")
    private Long transactionId;

    @Schema(description = "ID sản phẩm", example = "10001")
    private Long itemId;

    @Schema(description = "ID kho", example = "20002")
    private Long warehouseId;

    @Schema(description = "Số lượng mới", example = "150.0")
    private BigDecimal newQuantity;

    @Schema(description = "Đơn giá mới", example = "12500.0")
    private BigDecimal newUnitCost;

    @Schema(description = "ID lô mới để gán lại", example = "123456")
    private Long newLotId;

    @Schema(description = "Đánh dấu xóa dòng", defaultValue = "false")
    private Boolean delete;
}
