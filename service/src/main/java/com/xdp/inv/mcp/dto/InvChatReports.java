package com.xdp.inv.mcp.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

/**
 * DTO báo cáo cho chat, ghi rõ phạm vi thời gian và số dòng; không có tổng lượng khác đơn vị hoặc tiền.
 */
public final class InvChatReports {
    private InvChatReports() {
    }

    /**
     * Một dòng phát sinh có dấu và đơn vị; không phải số tồn và không kèm đơn giá/thành tiền.
     */
    public record Movement(
            String itemCode,
            String itemName,
            String siteCode,
            String warehouseCode,
            String transactionCode,
            String transactionType,
            String documentNumber,
            String lotCode,
            Instant transactionDate,
            BigDecimal quantity,
            String baseUnit,
            String exchangeUnit,
            Boolean canceled
    ) {
    }

    /**
     * Trang phát sinh trong khoảng inclusive theo contract báo cáo gốc và scope đã áp dụng.
     */
    public record Movements(
            Instant queriedAt,
            Instant fromInclusive,
            Instant toInclusive,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            InvChatPage<Movement> rows
    ) {
    }

    /**
     * Dòng cảnh báo lượng so Min/Max, không trả giá trị tiền từ báo cáo gốc.
     */
    public record Alert(
            String itemCode,
            String itemName,
            String unit,
            BigDecimal quantity,
            BigDecimal minimumQuantity,
            BigDecimal maximumQuantity
    ) {
    }

    /**
     * Trang cảnh báo cuối ngày; dataBeforeExclusive xác định biên cuối dữ liệu được tính.
     */
    public record Alerts(
            Instant queriedAt,
            LocalDate endOfDay,
            Instant dataBeforeExclusive,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            InvChatPage<Alert> rows
    ) {
    }
}
