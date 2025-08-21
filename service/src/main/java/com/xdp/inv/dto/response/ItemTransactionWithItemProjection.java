package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;

/**
 * Projection DTO để join ItemTransaction với Item
 * Lấy thông tin cần thiết cho việc tạo lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ItemTransactionWithItemProjection {
    
    // Từ ItemTransaction
    private Long id;
    private Long invHeader;
    private Long itemId;
    private String itemCode;
    private Long fromSite;
    private Long fromWarehouse;
    private Long toSite;
    private Long toWarehouse;
    private Double quantity;
    private String unit;
    private Double unitCost;
    private BigDecimal totalAmount;
    private String state;
    
    // Từ Item
    private String itemName;
    private String itemDescription;
    private Integer shelfLife;
    private String itemUnit;
    
    // Từ InvHeader (nếu cần)
    private Date transDate;
    private String invoiceNo;
    private String invHeaderCode;
}
