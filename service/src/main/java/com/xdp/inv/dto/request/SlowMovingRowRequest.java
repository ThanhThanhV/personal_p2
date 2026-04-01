package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SlowMovingRowRequest {
    private String siteName;
    private String warehouse;
    private String zone;
    private String rack;
    private String cell;
    private String createBy;
    private String itemCode;
    private String itemName;
    private String documentNumber;
    private String transactionType;
    private String transactionCode;
    private LocalDateTime transDate;
    private String lotCode;
    private String unitName;
    private String description;
    private BigDecimal quantity;      // Số lượng giao dịch
    private BigDecimal unitCost;
    private BigDecimal amount;
    private Long storageDays;
    private BigDecimal available;     // Số lượng tồn kho hiện tại của lô
    private Boolean canceled;
    private String refCode;
    private String refType;
}
