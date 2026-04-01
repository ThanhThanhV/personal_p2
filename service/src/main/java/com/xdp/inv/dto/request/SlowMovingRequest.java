package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SlowMovingRequest {
    private Long itemId;
    private String transactionCode;
    private String documentNumber;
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
    private String transactionType;
    private Boolean canceled;
    private String refCode;
    private String refType;
}
