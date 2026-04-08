package com.xdp.inv.dto.report.request;

import com.xdp.inv.dto.report.response.InvHeaderResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Optional;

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

    Boolean canceled;

    String refCode;
    String refType;
    String credit;
    String debit;

    public static TransactionRequest convertDTO(InvHeaderResponse response) {
        return TransactionRequest.builder()
                .itemId(response.getItemId())
                .transactionCode(response.getTransactionCode())
                .documentNumber(response.getDocumentNo())
                .transDate(response.getTransDate())
                .lotId(response.getLotId())
                .siteId(response.getSiteId())
                .warehouseId(response.getWarehouseId())
                .quantity(response.getQuantity())
                .unitCost(Optional.ofNullable(response.getUnitCost()).orElse(BigDecimal.ZERO))
                .amount(response.getTotalAmount())
                .transactionType(response.getTransactionType())
                .canceled(response.getCanceled())
                .refCode(response.getRefCode())
                .refType(response.getRefType())
                .credit(response.getCredit())
                .debit(response.getDebit())
                .build();
    }

    public static TransactionRequest convertDTO(Object[] row) {
        TransactionRequest dto = new TransactionRequest();
        try {
            dto.setItemId(((Number) row[0]).longValue());
            dto.setTransactionCode((String) row[1]);
            dto.setDocumentNumber((String) row[2]);

            // Xử lý ngày tháng
            Object transDateObj = row[3];
            if (transDateObj instanceof java.sql.Timestamp) {
                dto.setTransDate(((java.sql.Timestamp) transDateObj).toLocalDateTime());
            } else if (transDateObj instanceof java.time.LocalDateTime) {
                dto.setTransDate((java.time.LocalDateTime) transDateObj);
            } else {
                dto.setTransDate(null);
            }

            dto.setLotId(row[4] != null ? ((Number) row[4]).longValue() : null);
            dto.setSiteId(row[5] != null ? ((Number) row[5]).longValue() : null);
            dto.setWarehouseId(row[6] != null ? ((Number) row[6]).longValue() : null);

            // Xử lý số
            dto.setQuantity(convertToBigDecimal(row[7]));
            dto.setUnitCost(convertToBigDecimal(row[8]));
            dto.setAmount(convertToBigDecimal(row[9]));

            dto.setTransactionType((String) row[10]);
            dto.setCanceled(row[11] != null ? (Boolean) row[11] : false);
            dto.setRefCode((String) row[12]);
            dto.setRefType((String) row[13]);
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
