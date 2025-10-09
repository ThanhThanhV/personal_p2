package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Date;

/**
 * DTO for warehouse transaction statistics data
 * Contains only necessary information for statistics calculation
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WarehouseTransactionStatsDTO {
    private Long id;
    private String code;
    private Long invHeader;
    private Long itemId;
    private String itemCode;
    private Long fromSite;
    private Long fromWarehouse;
    private Long toSite;
    private Long toWarehouse;
    private String location;
    private Double quantity;
    private String unit;
    private Double unitCost;
    private BigDecimal totalAmount;
    private String state;
    
    // From InvHeader
    private String period;
    private String transaction;
    private String transCode;
    private String type;
    
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date transDate;
    
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date createDate;
    
    private Integer status;
    private Long companyId;
    private String createBy;
    private String updateBy;
}
