package com.xdp.scm_inv.sdk.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** Dieu kien tra cuu dong GR-PROD da ghi nhan trong mot ky. */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "Điều kiện tra cứu dòng nhập thành phẩm theo lệnh sản xuất")
public class PrdProdReceiptSearch {

    @NotNull
    @Schema(description = "Thời điểm bắt đầu kỳ, lấy cả mốc này",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant fromDate;

    @NotNull
    @Schema(description = "Thời điểm kết thúc kỳ, lấy cả mốc này",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant toDate;

    @Schema(description = "ID thành phẩm/BTP cần lọc; bỏ trống để lấy tất cả")
    private Long itemId;
}
