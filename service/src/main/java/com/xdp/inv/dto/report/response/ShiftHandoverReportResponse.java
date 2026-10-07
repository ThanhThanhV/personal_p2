package com.xdp.inv.dto.report.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Setter
@Getter
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ShiftHandoverReportResponse {

    @Schema(description = "Nhà máy tên")
    private String siteName;
    @Schema(description = "Kho")
    private String warehouse;
    @Schema(description = "Zone")
    private String zone;
    @Schema(description = "Rack")
    private String rack;
    @Schema(description = "Cell")
    private String cell;
    private String createBy; // người tạo
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "Tên vật tư / hàng hóa")
    private String itemName;
    @Schema(description = "Document number")
    private String documentNumber;
    @Schema(description = "Transaction loại")
    private String transactionType;
    @Schema(description = "Transaction mã")
    private String transactionCode;
    @Schema(description = "Ngày giao dịch")
    private LocalDateTime transDate;
    @Schema(description = "Mã số lô hàng")
    private String lotCode;
    @Schema(description = "Unit tên")
    private String unitName;
    @Schema(description = "Mô tả / Ghi chú")
    private String description;
    @Schema(description = "Tổng số lượng")
    private BigDecimal totalQuantity;
    @Schema(description = "Tổng unit giá vốn")
    private BigDecimal totalUnitCost;
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    private BigDecimal totalAmount;
    @Schema(description = "Đã hủy chứng từ hay không")
    private Boolean canceled;
    @Schema(description = "Mã tham chiếu")
    private String refCode;
    @Schema(description = "Loại tham chiếu")
    private String refType;

}
