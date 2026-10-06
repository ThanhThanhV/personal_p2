package com.xdp.inv.dto.report.response;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AverageCostByFactoryResponse {

    private String siteName; // tên nhà máy
    private String warehouseName; // tên kho
    private String itemCode; // mã hàng hóa vật tư
    private String itemName; // tên hàng hóa vật tư
    private Double averageCost; // giá trung bình

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant createdDate; // ngày tạo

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
        dto.setCreatedDate(row[5] != null ? (java.time.Instant) row[5] : null);
        dto.setTransactionCode((String) row[6]);
        dto.setRefCode((String) row[7]);
        return dto;
    }
}
