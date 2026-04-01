package com.xdp.inv.dto.request;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class ShiftHandoverReportRequest {
    private Long itemId;
    private String transactionCode; // mã giao dịch
    private String DocumentNumber; // số chứng từ
    private LocalDateTime transDate;
    private Long lotId;
    private Long siteId;
    private Long warehouseId;
    private Long locationId;
    private String description;
    private String createBy;
    private BigDecimal quantity;
    private BigDecimal unitCost;
    private BigDecimal amount;
    private String transactionType; // loại giao dịch: nhập, xuất, điều chuyển, kiểm kê
    private Boolean canceled;
    private String refCode;
    private String refType;
}
