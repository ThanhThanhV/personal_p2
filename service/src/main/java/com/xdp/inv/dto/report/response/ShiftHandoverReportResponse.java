package com.xdp.inv.dto.report.response;

import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Setter
@Getter
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ShiftHandoverReportResponse {

    private String siteName;
    private String warehouse;
    private String zone;
    private String rack;
    private String cell;
    private String createBy; // người tạo
    private String itemCode;
    private String itemName;
    private String documentNumber;
    private String transactionType;
    private String transactionCode;
    private LocalDateTime transDate;
    private String lotCode;
    private String unitName;
    private String description;
    private BigDecimal totalQuantity;
    private BigDecimal totalUnitCost;
    private BigDecimal totalAmount;
    private Boolean canceled;
    private String refCode;
    private String refType;

}
