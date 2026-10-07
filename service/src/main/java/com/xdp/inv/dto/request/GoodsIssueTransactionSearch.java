package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Điều kiện lọc danh sách phiếu xuất kho (GI) kèm dòng giao dịch")
public class GoodsIssueTransactionSearch {

    @NotNull
    @Schema(description = "Từ ngày chứng từ (documentDate >= fromDate)", example = "2026-10-01T00:00:00Z")
    Instant fromDate;

    @NotNull
    @Schema(description = "Đến ngày chứng từ (documentDate <= toDate)", example = "2026-10-31T23:59:59Z")
    Instant toDate;

    @Schema(description = "Danh sách ID hàng hóa; để trống = lấy tất cả hàng hóa")
    Set<Long> itemIds;

    @Schema(description = "Lọc theo trạng thái phiếu; để trống = mọi trạng thái")
    Set<Integer> statuses;
}
