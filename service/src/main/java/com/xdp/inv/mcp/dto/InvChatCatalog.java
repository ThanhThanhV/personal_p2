package com.xdp.inv.mcp.dto;

import java.time.Instant;
import java.util.List;

/**
 * Projection dành cho chat, không công bố giá vốn/tài khoản và metadata riêng của danh mục.
 */
public final class InvChatCatalog {
    private InvChatCatalog() {
    }

    public enum MatchMode {
        EXACT_CODE,
        KEYWORD,
        NORMALIZED_KEYWORD,
        SUGGESTION,
        NO_CANDIDATE,
        BROWSE
    }

    /**
     * Ứng viên hàng tối thiểu để khách chọn đúng mã và đơn vị; không phụ thuộc hàng còn tồn hay không.
     */
    public record Item(
            String code,
            String name,
            String unit
    ) {
    }

    /**
     * Nhãn site/kho; mã là định danh cho lượt tra tiếp theo, không tự thay bằng tên gần đúng.
     */
    public record Storage(
            String code,
            String name,
            String siteCode,
            String warehouseCode
    ) {
    }

    /**
     * Danh mục vị trí, khác với lượng tồn chính thức hoặc lượng vật lý WMS tại vị trí.
     */
    public record Location(String code, String name, String siteCode, String warehouseCode, String type) {
    }

    /**
     * Danh tính đã xác thực và trang site có quyền tổng hợp; queriedAt/timezone giúp agent hiểu các mốc tương đối.
     */
    public record Context(
            Long companyId,
            String userId,
            String timezone,
            Instant queriedAt,
            InvChatPage<Storage> sites,
            String scopePolicy
    ) {
    }

    /**
     * Kết quả tìm hàng. selectionRequired buộc xác nhận; candidatePoolLimited báo pool gợi ý chưa đầy đủ.
     */
    public record ItemMatches(
            String query,
            String matchedQuery,
            MatchMode matchMode,
            boolean selectionRequired,
            boolean candidatePoolLimited,
            InvChatPage<Item> candidates,
            List<String> guidance
    ) {
    }

    /**
     * Kết quả tìm kho cùng từ khóa thực tế đã dùng; SUGGESTION không có nghĩa khớp chính xác tên khách hỏi.
     */
    public record StorageMatches(
            String query,
            String matchedQuery,
            MatchMode matchMode,
            boolean selectionRequired,
            boolean candidatePoolLimited,
            InvChatPage<Storage> candidates
    ) {
    }
}
