package com.xdp.inv.report.item_history.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.List;

@Getter
@Setter
@Schema(
    description =
        "Bộ lọc báo cáo lịch sử hàng hóa V2; các trường để trống sẽ không giới hạn dữ liệu")
public class ItemHistoryReportRequest {

    @Schema(
        description = "Từ khóa tìm theo mã/tên hàng hóa, nhà máy, kho, lô hoặc mã giao dịch",
        example = "GR_20260613")
    private String keyword;

    @Schema(
        description = "Thời điểm giao dịch từ, bao gồm giá trị này; phải có timezone/offset",
        example = "2026-08-01T00:00:00+07:00")
    private Instant fromDate;

    @Schema(
        description = "Thời điểm giao dịch đến, bao gồm giá trị này; phải có timezone/offset",
        example = "2026-08-31T23:59:59+07:00")
    private Instant toDate;

    @Schema(description = "Danh sách ID hàng hóa")
    private List<Long> itemIds;

    @Schema(description = "Danh sách ID nhà máy")
    private List<Long> siteIds;

    @Schema(description = "Danh sách ID kho")
    private List<Long> warehouseIds;

    @Schema(
        description = "Danh sách loại giao dịch hiển thị",
        example = "[\"Nhập hàng\",\"Xuất hàng\"]")
    private List<String> transactionTypes;

    @Schema(description = "Danh sách mã giao dịch")
    private List<String> transactionCodes;

    @Schema(description = "Danh sách mã lô")
    private List<String> batchNumbers;

    @Schema(description = "Lọc trạng thái hủy; null lấy cả hai trạng thái")
    private Boolean canceled;
}
