package com.xdp.inv.dto.report.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class SlowMovingRequest {

    @Schema(description = "ID vật tư / hàng hóa")
    private Long itemId;
    @Schema(description = "Transaction mã")
    private String transactionCode;
    @Schema(description = "Document number")
    private String documentNumber;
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
    @Schema(description = "Transaction loại")
    private String transactionType;
    @Schema(description = "Đã hủy chứng từ hay không")
    private Boolean canceled;
    @Schema(description = "Mã tham chiếu")
    private String refCode;
    @Schema(description = "Loại tham chiếu")
    private String refType;

}
