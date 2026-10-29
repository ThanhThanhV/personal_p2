package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Yêu cầu tra cứu số lượng nhập kho thực tế cho các dòng hóa đơn tham chiếu INV/GR")
public class ActualReceiptQuantityRequest {
    @Schema(description = "Danh sách ID dòng phiếu kho (inv_transaction.id)")
    private Set<Long> invTransactionIds;

    @Schema(description = "Danh sách ID dòng lệnh nhập hàng (gr_transaction.id)")
    private Set<Long> grTransactionIds;
}
