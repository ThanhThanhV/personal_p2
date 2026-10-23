package com.xdp.inv.service.workflow.inv_header.handler;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;

/**
 * Hợp đồng cho một nhánh hoàn tất workflow InvHeader được factory lựa chọn trong transaction.
 * <p>Mỗi implementation xử lý đúng một kết quả nghiệp vụ: hoàn tài nguyên khi không duyệt,
 * release GI, release Transfer hoặc ghi sổ. Class điều phối chịu trách nhiệm context/khóa/transaction.</p>
 * <p>Handler sở hữu hoặc ủy quyền rõ điểm ghi header cuối của nhánh; sau complete, bộ điều phối
 * không save thêm. Lỗi phải được truyền ra để transaction rollback, không nuốt lỗi rồi báo thành công.</p>
 */
@FunctionalInterface
public interface InvHeaderCompletionHandler {
    void complete(RequestContext context, Integer status, InvHeaderDTO header);
}
