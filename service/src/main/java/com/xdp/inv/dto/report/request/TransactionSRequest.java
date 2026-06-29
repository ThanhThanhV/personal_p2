package com.xdp.inv.dto.report.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class TransactionSRequest {

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;
    @Schema(description = "Transaction mã")
    String transactionCode;
    @Schema(description = "Document number")
    String documentNumber;
    @Schema(description = "Ngày giao dịch")
    LocalDateTime transDate;
    @Schema(description = "Mã lô hàng")
    String lotCode;
    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;
    @Schema(description = "Mã kho hàng")
    String warehouseCode;
    String locationCode;
    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;
    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;
    @Schema(description = "Số tiền/giá trị")
    BigDecimal amount;
    @Schema(description = "Transaction loại")
    String transactionType;

    public static TransactionSRequest convertDTO(Object[] row) {
        TransactionSRequest dto = new TransactionSRequest();
        try {
            dto.setItemCode(com.xdp.inv.utils.RowMapperUtils.getString(row, 0));
            dto.setTransactionCode((String) row[1]);
            dto.setDocumentNumber((String) row[2]);

            Object transDateObj = row[3];
            if (transDateObj instanceof java.sql.Timestamp) {
                dto.setTransDate(((java.sql.Timestamp) transDateObj).toLocalDateTime());
            } else if (transDateObj instanceof LocalDateTime) {
                dto.setTransDate((LocalDateTime) transDateObj);
            } else {
                dto.setTransDate(null);
            }

            dto.setLotCode(com.xdp.inv.utils.RowMapperUtils.getString(row, 4));
            dto.setSiteCode(com.xdp.inv.utils.RowMapperUtils.getString(row, 5));
            dto.setWarehouseCode(com.xdp.inv.utils.RowMapperUtils.getString(row, 6));
            dto.setLocationCode(com.xdp.inv.utils.RowMapperUtils.getString(row, 7)); // Fix null

            dto.setQuantity(convertToBigDecimal(row[8]));
            dto.setUnitCost(convertToBigDecimal(row[9]));
            dto.setAmount(convertToBigDecimal(row[10]));

            dto.setTransactionType((String) row[11]);
        } catch (Exception e) {
            throw new RuntimeException("Lỗi convert dữ liệu giao dịch tại dòng: " + Arrays.toString(row), e);
        }
        return dto;
    }

    private static BigDecimal convertToBigDecimal(Object obj) {
        if (obj == null) return BigDecimal.ZERO;
        if (obj instanceof BigDecimal) return (BigDecimal) obj;
        if (obj instanceof Double) return BigDecimal.valueOf((Double) obj);
        if (obj instanceof Float) return BigDecimal.valueOf((Float) obj);
        if (obj instanceof Integer) return BigDecimal.valueOf((Integer) obj);
        if (obj instanceof Long) return BigDecimal.valueOf((Long) obj);
        if (obj instanceof String) {
            try {
                return new BigDecimal((String) obj);
            } catch (NumberFormatException e) {
                return BigDecimal.ZERO;
            }
        }
        return BigDecimal.ZERO;
    }

}
