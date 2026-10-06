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
public class SlowMovingRowRequest {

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
    @Schema(description = "Người tạo bản ghi")
    private String createBy;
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
    private BigDecimal quantity;      // Số lượng giao dịch
    @Schema(description = "Đơn giá vốn vật tư")
    private BigDecimal unitCost;
    @Schema(description = "Số tiền/giá trị")
    private BigDecimal amount;
    @Schema(description = "Storage days")
    private Long storageDays;
    private BigDecimal available;     // Số lượng tồn kho hiện tại của lô
    @Schema(description = "Đã hủy chứng từ hay không")
    private Boolean canceled;
    @Schema(description = "Mã tham chiếu")
    private String refCode;
    @Schema(description = "Loại tham chiếu")
    private String refType;

}
