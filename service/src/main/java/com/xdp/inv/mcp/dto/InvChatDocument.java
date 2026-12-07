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
     * Phạm vi công việc độc lập trạng thái phiếu; không suy quyền thao tác từ quyền đọc.
     */
    public enum WorkScope {VISIBLE, MY_REQUESTS, MY_PENDING, MY_PROCESSED}

    /**
     * Chỉ công bố chứng cứ marker, không suy đã ghi sổ từ trạng thái APPROVED.
     */
    public enum PostingState {POSTED, AWAITING_EXECUTION, CANCELLED_BEFORE_POSTING, NOT_CONFIRMED}

    public record Execution(PostingState postingState, boolean cancelled, String requestSourceType) {
    }

    /**
     * Tham chiếu được lưu tại Kho; không chứa chi tiết hoặc giá của chứng từ nguồn ở app khác.
     */
    public record Reference(String type, String documentCode, String lineCode) {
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
            Integer status,
            String mfeLink
    ) {
        public Summary(String code, String transaction, String transType, String documentNo,
                       Instant documentDate, Instant transDate, Integer status) {
            this(code, transaction, transType, documentNo, documentDate, transDate, status, null);
        }

        /**
         * Bổ sung link tại adapter đã kiểm quyền, không dùng static resolver toàn cục.
         */
        public Summary withMfeLink(String link) {
            return new Summary(code, transaction, transType, documentNo, documentDate, transDate, status, link);
        }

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
            InvChatPage<Line> lines,
            Execution execution,
            Reference reference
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
        private Reference reference;
    }
}
