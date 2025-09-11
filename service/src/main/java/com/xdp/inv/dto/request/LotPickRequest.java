package com.xdp.inv.dto.request;

import lombok.Data;

import java.util.Date;
import java.util.List;

@Data
public class LotPickRequest {
    private Long invHeaderId;
    private Long invTransactionId;
    private Long itemId;
    private Long warehouseId;
    private Long siteId;
    private Double quantity;
    private String unit;
    private String transType; // GI-SO, GI-PROD, etc.
    private String reason;
    private List<LotPickItem> pickItems;
    private String allocationMethod; // FIFO, LIFO, FEFO, AVERAGE
    private Date pickExpiredDate; // Thời hạn pick (cho reserve)
}
