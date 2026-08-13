package com.xdp.inv.report.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.time.Instant;
import java.util.List;

@Schema(description = "Kết quả báo cáo nhập-xuất-tồn mới có kỳ báo cáo, tổng cộng và phân trang")
public record InventoryBalanceReportResponse(
        @Schema(description = "Tháng bắt đầu người dùng yêu cầu")
        LocalDate fromMonth,
        @Schema(description = "Tháng kết thúc người dùng yêu cầu")
        LocalDate toMonth,
        @Schema(description = "Tháng dữ liệu đã chốt đầu tiên thực tế được đọc")
        LocalDate dataFromMonth,
        @Schema(description = "Tháng dữ liệu đã chốt cuối cùng thực tế được đọc")
        LocalDate dataToMonth,
        @Schema(description = "Số tháng đã chốt thực tế trong khoảng")
        long includedMonthCount,
        @Schema(description = "True khi tất cả tháng trong khoảng yêu cầu đều đã có dữ liệu closed")
        boolean completePeriod,
        @Schema(description = "Thời điểm checkpoint tháng cuối được chốt")
        Instant dataClosedAt,
        @Schema(description = "Thời điểm tồn kho hiện tại được cập nhật gần nhất")
        Instant sourceLastModifiedAt,
        @Schema(description = "True khi tháng cuối là tháng mới nhất nhưng tồn kho đã thay đổi sau lúc chốt; cần rebuild summary")
        boolean staleData,
        @Schema(description = "True khi kết quả đã ghép giao dịch phát sinh chưa chốt của tháng hiện tại")
        boolean realtimeIncluded,
        @Schema(description = "Thời điểm cuối cùng lấy giao dịch realtime; null nếu chỉ đọc kỳ đã chốt")
        Instant dataAsOf,
        @Schema(description = "Cấp báo cáo kho hoặc vị trí")
        InventoryBalanceScope scope,
        @Schema(description = "Tổng của toàn bộ kết quả sau bộ lọc")
        InventoryBalanceReportTotal total,
        @Schema(description = "Dữ liệu của trang hiện tại")
        List<InventoryBalanceReportRow> content,
        @Schema(description = "Số trang hiện tại, bắt đầu từ 0")
        int page,
        @Schema(description = "Kích thước trang")
        int size,
        @Schema(description = "Tổng số dòng sau bộ lọc")
        long totalElements,
        @Schema(description = "Tổng số trang")
        int totalPages
) {
}
