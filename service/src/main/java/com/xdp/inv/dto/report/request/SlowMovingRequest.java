package com.xdp.inv.dto.report.request;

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
