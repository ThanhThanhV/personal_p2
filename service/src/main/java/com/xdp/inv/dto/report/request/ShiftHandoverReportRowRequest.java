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
public class ShiftHandoverReportRowRequest {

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
    private String documentNumber; // số chứng từ
    private String transactionType; // loại giao dịch
    private String transactionCode; // mã giao dịch
    @Schema(description = "Ngày giao dịch")
    private LocalDateTime transDate;
    @Schema(description = "Mã số lô hàng")
    private String lotCode;
    @Schema(description = "Unit tên")
    private String unitName;
    @Schema(description = "Mô tả / Ghi chú")
    private String description;
    @Schema(description = "Số lượng giao dịch")
    private BigDecimal quantity;
    private BigDecimal unitCost; // đơn giá
    private BigDecimal amount; // thành tiền
    private Boolean canceled; // đã hủy hay chưa
    @Schema(description = "Mã tham chiếu")
    private String refCode;
    @Schema(description = "Loại tham chiếu")
    private String refType;

}
