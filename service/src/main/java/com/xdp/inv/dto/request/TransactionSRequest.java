package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class TransactionSRequest {
    Long itemId;
    String transactionCode;
    String documentNumber;
    LocalDateTime transDate;
    Long lotId;
    Long siteId;
    Long warehouseId;
    Long locationId;                  // <-- thêm
    BigDecimal quantity;
    BigDecimal unitCost;
    BigDecimal amount;
    String transactionType;

    public static TransactionSRequest convertDTO(Object[] row) {
        TransactionSRequest dto = new TransactionSRequest();
        try {
            dto.setItemId(row[0] != null ? ((Number) row[0]).longValue() : null);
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

            dto.setLotId(row[4] != null ? ((Number) row[4]).longValue() : null);
            dto.setSiteId(row[5] != null ? ((Number) row[5]).longValue() : null);
            dto.setWarehouseId(row[6] != null ? ((Number) row[6]).longValue() : null);
            dto.setLocationId(row[7] != null ? ((Number) row[7]).longValue() : null); // Fix null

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
