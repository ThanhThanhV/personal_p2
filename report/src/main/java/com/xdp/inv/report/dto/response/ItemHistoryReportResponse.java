package com.xdp.inv.report.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ItemHistoryReportResponse", description = "Một dòng lịch sử giao dịch hàng hóa")
public class ItemHistoryReportResponse {

    @Schema(description = "Mã hàng hóa", example = "ITEM-001")
    String itemCode;

    @Schema(description = "Tên hàng hóa", example = "Thép cuộn")
    String itemName;

    @Schema(description = "Mã nhà máy", example = "SITE-HCM")
    String siteCode;

    @Schema(description = "Tên nhà máy", example = "Nhà máy Hồ Chí Minh")
    String siteName;

    @Schema(description = "Mã kho", example = "WH-01")
    String warehouseCode;

    @Schema(description = "Tên kho", example = "Kho nguyên vật liệu")
    String warehouseName;

    @Schema(description = "Loại giao dịch", example = "Nhập hàng")
    String transactionType;

    @Schema(description = "Mã lô", example = "LOT-001")
    String batchNumber;

    @Schema(description = "Mã giao dịch", example = "GR-0001")
    String transactionCode;

    @Schema(description = "Số chứng từ", example = "PO-0001")
    String documentNumber;

    @Schema(description = "Ngày giờ giao dịch")
    LocalDateTime transactionDate;

    @Schema(description = "Số lượng đã áp dụng cấu hình làm tròn")
    BigDecimal quantity;

    @Schema(description = "Tổng đơn giá theo cách nhóm của báo cáo cũ")
    BigDecimal unitCost;

    @Schema(description = "Thành tiền đã áp dụng cấu hình làm tròn")
    BigDecimal amount;

    @Schema(description = "Chứng từ đã bị hủy")
    Boolean canceled;

    @Schema(description = "Mã tham chiếu")
    String refCode;

    @Schema(description = "Loại tham chiếu")
    String refType;
}
