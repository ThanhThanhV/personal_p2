package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class TransactionRequest {
     Long itemId;
     String transactionCode;
     String documentNumber;
     LocalDateTime transDate;
     Long lotId;
     Long siteId;
     Long warehouseId;
     BigDecimal quantity;
     BigDecimal unitCost;
     BigDecimal amount;
     String transactionType;


}
