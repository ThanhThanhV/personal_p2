package com.xdp.inv.dto.report.request;

import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Transaction mã")
    String transactionCode;

    @Schema(description = "Document number")
    String documentNumber;

    @Schema(description = "Ngày giao dịch")
    LocalDateTime transDate;

    @Schema(description = "ID lô hàng")
    Long lotId;

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

    @Schema(description = "Số tiền/giá trị")
    BigDecimal amount;

    @Schema(description = "Transaction loại")
    String transactionType;

    @Schema(description = "Đã hủy chứng từ hay không")
    Boolean canceled;

    @Schema(description = "Mã tham chiếu")
    String refCode;

    @Schema(description = "Loại tham chiếu")
    String refType;

    @Schema(description = "Tài khoản kế toán ghi Có")
    String credit;

    @Schema(description = "Tài khoản kế toán ghi Nợ")
    String debit;

    @Schema(description = "Đơn vị quy đổi (từ inv_transaction.unit)")
    String unit;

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
                .unit(response.getUnit())
                .build();
    }

    public static TransactionRequest convertDTO(Object[] row) {
        TransactionRequest dto = new TransactionRequest();
        try {
            dto.setItemId(com.xdp.inv.utils.RowMapperUtils.getLong(row, 0));
            dto.setTransactionCode((String) row[1]);
            dto.setDocumentNumber((String) row[2]);

            // Xử lý ngày tháng
            dto.setTransDate(com.xdp.inv.utils.RowMapperUtils.getDateTime(row, 3));

            dto.setLotId(com.xdp.inv.utils.RowMapperUtils.getLong(row, 4));
            dto.setSiteId(com.xdp.inv.utils.RowMapperUtils.getLong(row, 5));
            dto.setWarehouseId(com.xdp.inv.utils.RowMapperUtils.getLong(row, 6));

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
