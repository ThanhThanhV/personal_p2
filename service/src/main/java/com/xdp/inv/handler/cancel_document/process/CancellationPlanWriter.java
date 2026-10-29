package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;

import java.util.List;

/**
 * Ghi kết quả hủy và toàn bộ lịch sử bị ảnh hưởng trong cùng một transaction.
 */
public interface CancellationPlanWriter {
    /** Chạy cùng planner như phê duyệt trên snapshot tạm; không ghi master/history hay gọi tích hợp. */
    void validate(RequestContext context, DocumentResult result);

    /**
     * Planner phải hoàn tất trước khi repository đầu tiên được gọi; callback tích hợp
     * chỉ chạy sau khi transaction tồn kho commit thành công.
     */
    void write(RequestContext context, List<InvHeaderDTO> headers, DocumentResult result,
               AfterCommit afterCommit);

    @FunctionalInterface
    interface AfterCommit {
        void run(RequestContext context, List<InvHeaderDTO> headers, DocumentResult result);
    }
}
