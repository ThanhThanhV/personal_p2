package com.xdp.inv.dto.report.request;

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
public class ShiftHandoverReportRowRequest {

    private String siteName;
    private String warehouse;
    private String zone;
    private String rack;
    private String cell;
    private String createBy; // người tạo
    private String itemCode;
    private String itemName;
    private String documentNumber; // số chứng từ
    private String transactionType; // loại giao dịch
    private String transactionCode; // mã giao dịch
    private LocalDateTime transDate;
    private String lotCode;
    private String unitName;
    private String description;
    private BigDecimal quantity;
    private BigDecimal unitCost; // đơn giá
    private BigDecimal amount; // thành tiền
    private Boolean canceled; // đã hủy hay chưa
    private String refCode;
    private String refType;

}
