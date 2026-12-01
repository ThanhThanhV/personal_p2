package com.xdp.inv.mcp.dto;

import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InventoryMovementDTO;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * DTO chứng từ dành cho chat. Không công bố entity, JSON data nội bộ, audit actor hoặc giá vốn.
 */
public final class InvChatDocument {
    private InvChatDocument() {
    }

    /**
     * Tóm tắt đầu phiếu; ngày chứng từ khác ngày giao dịch và trạng thái duyệt không tự chứng minh đã ghi sổ.
     */
    public record Summary(
            String code,
            String transaction,
            String transType,
            String documentNo,
            Instant documentDate,
            Instant transDate,
            Integer status
    ) {
        /**
         * Map tóm tắt đầu phiếu, giữ mã trạng thái gốc và bỏ các trường giá/audit/JSON nội bộ.
         */
        public static Summary from(InvHeaderDTO source) {
            return new Summary(source.getCode(), source.getTransaction(), source.getTransType(), source.getDocumentNo(),
                    source.getDocumentDate(), source.getTransDate(), source.getStatus());
        }
    }

    /**
     * Đầu phiếu và trang dòng đã kiểm quyền toàn phiếu, gồm cả site nguồn và đích.
     */
    public record Detail(
            Instant queriedAt,
            Summary header,
            InvChatPage<Line> lines
    ) {
    }

    /**
     * Dùng base chiều nguồn/đích của hệ thống, không mang dữ liệu giá hoặc tài khoản.
     */
    @Getter
    @Setter
    public static class Line extends InventoryMovementDTO {
        private Long lineId;
        private BigDecimal quantity;
        private String unit;
    }
}
