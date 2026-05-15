package com.xdp.inv.dto.response;

// import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * DTO for warehouse transaction statistics data
 * Contains only necessary information for statistics calculation
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class WarehouseTransactionStatsDTO {

    Long id;

    String code;

    Long refId;

    String refCode;

    Long invHeader;

    Long itemId;

    String itemCode;

    Long siteId;

    Long warehouseId;

    // Long fromSite;

    // Long fromWarehouse;

    // Long toSite;

    // Long toWarehouse;

    // ID cua Vi tri trong Kho
    Long locationId;

    // Ma cua Vi tri trong Kho
    String locationCode;

    // Loai cua Vi tri trong Kho
    String locationType;

    Double quantity;

    String unit;

    Double unitCost;

    BigDecimal totalAmount;

    String state;

    // From InvHeader
    String period;

    String transaction;

    String transCode;

    String type;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant transDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant createDate;

    Integer status;

    Long companyId;

    String createBy;

    String updateBy;

}
