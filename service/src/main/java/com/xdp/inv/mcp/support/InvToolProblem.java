package com.xdp.inv.mcp.support;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.dto.InvToolResult.Status;
import lombok.Getter;

/**
 * Chỉ mang message key đã biết; không chuyển lỗi hạ tầng/SQL vào nội dung chat.
 */
@Getter
public final class InvToolProblem extends RuntimeException {
    private final Status status;
    private final String messageKey;

    public InvToolProblem(Status status, String messageKey) {
        super(messageKey);
        this.status = status;
        this.messageKey = messageKey;
    }

    /**
     * Tạo lỗi bộ lọc không hợp lệ dùng message key chung.
     */
    public static InvToolProblem invalid() {
        return new InvToolProblem(Status.INVALID_FILTER, InvMcpConstants.Messages.INVALID);
    }

    /**
     * Tạo lỗi từ chối truy cập, không tiết lộ mã thuộc tenant hoặc scope nào khác.
     */
    public static InvToolProblem denied() {
        return new InvToolProblem(Status.FORBIDDEN, InvMcpConstants.Messages.DENIED);
    }

    /**
     * Tạo kết quả không resolve đủ mã; không được diễn giải thành tồn bằng không.
     */
    public static InvToolProblem noMatch() {
        return new InvToolProblem(Status.NO_MATCH, InvMcpConstants.Messages.NO_MATCH);
    }
}
