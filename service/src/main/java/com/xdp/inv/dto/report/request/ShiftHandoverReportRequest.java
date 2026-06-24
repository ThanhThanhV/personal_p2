package com.xdp.inv.dto.report.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ShiftHandoverReportRequest {

    @Schema(description = "ID vật tư / hàng hóa")
    private Long itemId;
    private String transactionCode; // mã giao dịch
    private String DocumentNumber; // số chứng từ
    @Schema(description = "Ngày giao dịch")
    private LocalDateTime transDate;
    @Schema(description = "ID lô hàng")
    private Long lotId;
    @Schema(description = "ID nhà máy / chi nhánh")
    private Long siteId;
    @Schema(description = "ID kho hàng")
    private Long warehouseId;
    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    private Long locationId;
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
    private String transactionType; // loại giao dịch: nhập, xuất, điều chuyển, kiểm kê
    @Schema(description = "Đã hủy chứng từ hay không")
    private Boolean canceled;
    @Schema(description = "Mã tham chiếu")
    private String refCode;
    @Schema(description = "Loại tham chiếu")
    private String refType;

}
