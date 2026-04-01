package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AverageCostByFactoryResponse {

    private String siteName; // tên nhà máy
    private String warehouseName; // tên kho
    private String itemCode; // mã hàng hóa vật tư
    private String itemName; // tên hàng hóa vật tư
    private Double averageCost; // giá trung bình
    private Date createdDate; // ngày tạo
    private String transactionCode; // mã giao dịch
    private String refCode; // mã tham chiếu (nếu có)
    private String refType; // loại tham chiếu (nếu có)

    private AverageCostByFactoryResponse mapToDto(Object[] row) {
        AverageCostByFactoryResponse dto = new AverageCostByFactoryResponse();
        dto.setSiteName((String) row[0]);
        dto.setWarehouseName((String) row[1]);
        dto.setItemCode((String) row[2]);
        dto.setItemName((String) row[3]);
        dto.setAverageCost(row[4] != null ? ((Number) row[4]).doubleValue() : null);
        dto.setCreatedDate(row[5] != null ? (java.util.Date) row[5] : null);
        dto.setTransactionCode((String) row[6]);
        dto.setRefCode((String) row[7]);
        return dto;
    }
}
