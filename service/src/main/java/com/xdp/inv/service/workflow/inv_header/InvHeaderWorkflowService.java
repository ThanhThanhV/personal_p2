package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService.LockPlan;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

/**
 * Đầu vào chung cho vòng đời phê duyệt chứng từ kho, được InvHeaderService gọi từ API hiện có.
 * <p><b>Phân công:</b> start gửi duyệt, cancel thu hồi yêu cầu, finish nhận quyết định từ workflow.
 * Nghiệp vụ từng bước được giao cho submission/cancellation/completion; class này giữ thứ tự điều phối.</p>
 * <p><b>Start/cancel:</b> đọc snapshot để lập tập khóa, lấy khóa rồi mới mở transaction nghiệp vụ.
 * Start kiểm tra lại snapshot cần bảo vệ dưới khóa; cancel giữ guard riêng của luồng hủy.
 * Core và WMS dùng chung khóa phiếu/nguồn/tồn; commit hoặc rollback phải kết thúc trước khi nhả khóa.</p>
 * <p><b>Finish:</b> chuyển sang CompletionService để bao thêm audit context và chọn handler phù hợp.
 * Bộ điều phối không tự save header; bước nghiệp vụ sở hữu lần ghi cuối của command.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderWorkflowService {

    private final InvHeaderWorkflowLockService locks;
    private final TransactionTemplate transactions;
    private final InvHeaderSubmissionService submission;
    private final InvHeaderCancellationService cancellation;
    private final InvHeaderCompletionService completion;

    /**
     * Gửi duyệt: khóa trước transaction, tái kiểm snapshot rồi giao SubmissionService chốt PENDING.
     */
    public InvHeader start(RequestContext context, Long id) {
        if (id == null || id <= 0) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        LockPlan plan = locks.planStart(context, id);
        return locks.execute(plan, () -> transactions.execute(status -> {
            locks.validateLockedSnapshot(context, plan);
            return submission.submit(context, id);
        }));
    }

    /**
     * Lập khóa hủy theo trạng thái/nguồn hiện tại; CancellationService hoàn nguồn và sở hữu lần ghi cuối.
     */
    public InvHeader cancel(RequestContext context, Integer status, WorkflowRequest request) {
        Long id = Optional.ofNullable(request.getRootId()).orElse(0L);
        LockPlan plan = locks.planCancel(context, id);
        return locks.execute(plan, () -> transactions.execute(transaction -> {
            locks.validateLockedSnapshot(context, plan);
            return cancellation.cancel(context, status, request);
        }));
    }

    /**
     * Chuyển callback sang completion để bao audit context và lựa chọn đúng nhánh xử lý.
     */
    public void finish(RequestContext context, Integer status, WorkflowRequest request) {
        completion.finish(context, status, request);
    }
}
