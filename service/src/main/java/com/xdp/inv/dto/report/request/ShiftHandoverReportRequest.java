package com.xdp.inv.dto.report.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ShiftHandoverReportRequest {

    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;

    @Schema(description = "Mã giao dịch kho")
    private String transactionCode;

    @Schema(description = "Số chứng từ")
    private String DocumentNumber;

    @Schema(description = "Ngày giao dịch")
    private LocalDateTime transDate;

    @Schema(description = "Mã lô hàng")
    private String lotCode;

    @Schema(description = "Mã nhà máy / chi nhánh")
    private String siteCode;

    @Schema(description = "Mã kho hàng")
    private String warehouseCode;

    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    private String locationCode;

    @Schema(description = "Mô tả / Ghi chú")
    private String description;

    @Schema(description = "Người tạo bản ghi")
    private String createBy;

    @Schema(description = "Số lượng giao dịch")
    private BigDecimal quantity;

    @Schema(description = "Đơn giá vốn vật tư")
    private BigDecimal unitCost;

    @Schema(description = "Số tiền/giá trị")
    private BigDecimal amount;

    @Schema(description = "Loại giao dịch đã diễn giải: nhập, xuất, điều chuyển hoặc kiểm kê")
    private String transactionType;

    @Schema(description = "Đã hủy chứng từ hay không")
    private Boolean canceled;

    @Schema(description = "Mã tham chiếu")
    private String refCode;

    @Schema(description = "Loại tham chiếu")
    private String refType;

}
