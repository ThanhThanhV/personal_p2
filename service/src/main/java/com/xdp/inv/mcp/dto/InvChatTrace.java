package com.xdp.inv.mcp.dto;

import com.xdp.scm_inv.sdk.dto.InventoryDimensionDTO;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;

/**
 * DTO truy vết số dư lô và vị trí serial; tách rõ lượng nhập, số dư còn lại và trạng thái serial.
 */
public final class InvChatTrace {
    private InvChatTrace() {
    }

    @Getter
    @Setter
    public static class Lot extends InventoryDimensionDTO {
        private BigDecimal receivedQuantity;
        private BigDecimal remainingQuantity;
        private String unit;
        private Instant receivedAt;
        private Instant expiredAt;
    }

    /**
     * Trạng thái và vị trí hiện tại của serial do handler hệ thống trả, không suy thành số lượng hàng.
     */
    public record Serial(
            String serialCode,
            String supplierSerialCode,
            String itemCode,
            String itemName,
            String siteCode,
            String warehouseCode,
            String locationCode,
            String lotCode,
            String state,
            String lifecycleStatus,
            Boolean inStock,
            Boolean reserved
    ) {
    }

    /**
     * Trang lô và cửa sổ HSD đã lọc trước paging; số dư lô không phải khả dụng sau allocation.
     */
    public record Lots(
            Instant queriedAt,
            Instant expiredAfterExclusive,
            Instant expiredOnOrBefore,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            InvChatPage<Lot> rows
    ) {
    }

    /**
     * Trang serial được lọc theo vị trí hiện tại thuộc các site/kho được phép.
     */
    public record Serials(
            Instant queriedAt,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            InvChatPage<Serial> rows
    ) {
    }
}
