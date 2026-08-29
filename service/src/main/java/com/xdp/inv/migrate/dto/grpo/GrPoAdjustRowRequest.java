package com.xdp.inv.migrate.dto.grpo;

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
@Schema(description = "Chi tiết dòng GR-PO cần điều chỉnh hoặc xóa")
public class GrPoAdjustRowRequest {

    @Schema(description = "ID dòng giao dịch trong inv_transaction", example = "102930491023")
    private Long transactionId;

    @Schema(description = "ID dòng nguồn gr_transaction bên PO; bắt buộc với dòng mới",
            example = "102930491024")
    private Long sourceTransactionId;

    @Schema(description = "ID sản phẩm", example = "10001")
    private Long itemId;

    @Schema(description = "ID kho", example = "20002")
    private Long warehouseId;

    @Schema(description = "Số lượng mới sau điều chỉnh", example = "150.0")
    private BigDecimal newQuantity;

    @Schema(description = "Đơn giá mới sau điều chỉnh", example = "12500.0")
    private BigDecimal newUnitCost;

    @Schema(description = "Đánh dấu xóa dòng này khỏi phiếu", defaultValue = "false")
    private Boolean delete;
}
