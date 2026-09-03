package com.xdp.inv.handler.cancel_document.process;

import java.time.Instant;

/**
 * Dòng giao dịch phía sau khiến việc hủy chứng từ không còn an toàn.
 * Projection chỉ dùng để trả lỗi nghiệp vụ, không dùng để tính tồn hoặc giá vốn.
 */
public interface CancellationBlockingMovement {
    Long getHeaderId();
    String getHeaderCode();
    String getTransactionType();
    String getTransType();
    Instant getTransDate();
    String getItemCode();
    String getSiteCode();
}
