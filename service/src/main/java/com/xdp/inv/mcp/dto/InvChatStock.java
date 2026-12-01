package com.xdp.inv.mcp.dto;

import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;

/**
 * Kết quả tồn chính thức theo scope đã xác thực. stockBeforeExclusive chỉ điều khiển nguồn onHand;
 * allocationsAsOf là mốc giữ hiện tại. rows là một trang, không đại diện tổng lượng của toàn bộ kết quả.
 */
public record InvChatStock(
        Instant queriedAt,
        Instant stockBeforeExclusive,
        Instant allocationsAsOf,
        Set<String> siteCodes,
        Set<String> warehouseCodes,
        Set<String> itemCodes,
        InvChatPage<Row> rows
) {
    /**
     * Một bucket tồn chính thức. available giữ nguyên phép trừ và có thể âm, không gộp với tồn vật lý WMS.
     */
    public record Row(
            String itemCode,
            String itemName,
            String siteCode,
            String siteName,
            String warehouseCode,
            String warehouseName,
            String locationCode,
            String locationName,
            String locationType,
            String unit,
            BigDecimal onHand,
            BigDecimal allocated,
            BigDecimal available,
            BigDecimal allocatedSo,
            BigDecimal allocatedDo,
            BigDecimal allocatedGi
    ) {
        /**
         * Map nguyên số lượng BigDecimal và chiều hiển thị, không đưa giá hoặc tài khoản vào kết quả chat.
         */
        public static Row from(ItemWarehouseAvailabilityRow row) {
            return new Row(row.getItemCode(), row.getItemName(), row.getSiteCode(), row.getSiteName(),
                    row.getWarehouseCode(), row.getWarehouseName(), row.getLocationCode(), row.getLocationName(),
                    row.getLocationType(), row.getUnit(), row.getOnHand(), row.getAllocated(), row.getAvailable(),
                    row.getAllocatedSo(), row.getAllocatedDo(), row.getAllocatedGi());
        }
    }
}
