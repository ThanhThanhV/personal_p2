package com.xdp.inv.report.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Set;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ItemHistoryReportRequest", description = "Điều kiện báo cáo lịch sử hàng hóa")
public class ItemHistoryReportRequest extends BaseReportRequest {

    @Size(max = 1000)
    @Schema(description = "Các mã lô; bỏ trống để lấy tất cả", example = "[\"LOT-001\"]")
    Set<String> lotCodes;

    @Size(max = 1000)
    @Schema(description = "Các mã giao dịch; bỏ trống để lấy tất cả", example = "[\"GR-0001\"]")
    Set<String> transactionCodes;

    @Schema(description = "Lọc theo trạng thái hủy; bỏ trống để lấy cả hai", example = "false")
    Boolean canceled;
}
