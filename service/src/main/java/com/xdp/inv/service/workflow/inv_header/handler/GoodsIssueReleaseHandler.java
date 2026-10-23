package com.xdp.inv.service.workflow.inv_header.handler;

import com.xdp.inv.service.header.execution.InvHeaderExecutionService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Nhánh APPROVED cho GI trực tiếp cần local Picking trước khi ghi sổ.
 * <p>Factory chọn handler này cho GI không lấy nguồn từ REQ-GI. Handler giao việc đánh dấu
 * APPROVED/RELEASED_FOR_PICKING và ghi header cho InvHeaderExecutionService.</p>
 * <p>Release là cho phép đi tiếp phần thực thi, chưa chạy calculation ghi sổ tồn kho.
 * Khi Picking đủ điều kiện, command execution riêng mới gọi posting. Handler không save lại
 * sau execution; callback lặp được execution kiểm marker RELEASED/POSTED.</p>
 */
@Service
@RequiredArgsConstructor
public class GoodsIssueReleaseHandler implements InvHeaderCompletionHandler {

    private final InvHeaderExecutionService executionService;

    @Override
    public void complete(RequestContext context, Integer status, InvHeaderDTO header) {
        executionService.releaseGoodsIssueForPicking(context, header.getId());
    }
}
