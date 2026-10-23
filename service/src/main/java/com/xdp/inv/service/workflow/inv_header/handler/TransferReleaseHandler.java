package com.xdp.inv.service.workflow.inv_header.handler;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.execution.InvHeaderExecutionService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Nhánh APPROVED cho Transfer từ request WMS cần task thực thi trước khi ghi sổ.
 * <p>Handler chuyển header sang execution service để ghi trạng thái release một lần.
 * Nếu cấu hình tự tạo task, execution đăng ký tạo sau commit theo cơ chế hiện hành.</p>
 * <p>Factory có thể truyền thẳng header vừa dùng chọn route vào release để tránh đọc thêm;
 * complete vẫn hỗ trợ đường gọi nhận DTO bằng cách đọc header qua DocumentReader.</p>
 * <p>Release chưa ghi biến động kho. Task hoàn tất sẽ kích hoạt command posting riêng;
 * handler không lưu thêm hoặc tự chạy calculation sau khi release trả về.</p>
 */
@Service
@RequiredArgsConstructor
public class TransferReleaseHandler implements InvHeaderCompletionHandler {

    private final InvHeaderExecutionService executionService;
    private final InvHeaderDocumentReader documents;

    @Override
    public void complete(RequestContext context, Integer status, InvHeaderDTO header) {
        release(context, documents.findById(context, header.getId()));
    }

    public void release(RequestContext context, InvHeader header) {
        executionService.releaseTransferForExecution(context, header);
    }
}
