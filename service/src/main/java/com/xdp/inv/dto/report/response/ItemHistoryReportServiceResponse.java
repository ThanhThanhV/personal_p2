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
public class ItemHistoryReportServiceResponse {

    private String itemName; // tên hàng hóa
    private String siteName; // tên nhà máy
    private String warehouseName; // tên kho hàng
    private String transactionType; // loại giao dịch (nhập, xuất, điều chuyển,...)
    private String batchNumber; // số lô hàng
    private String transactionCode; // mã giao dịch
    private LocalDateTime transactionDate; // ngày giao dịch
    private BigDecimal quantity; // số lượng
    private BigDecimal unitCost;     // total unit_cost đơn giá
    private BigDecimal amount; // thành tiền
    private Boolean canceled; // đã bị hủy hay chưa
    private String refCode; // mã tham chiếu (nếu có)
    private String refType; // loại tham chiếu (nếu có)

}
