package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.workflow.WorkflowHandler;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService.LockPlan;
import com.xdp.inv.service.workflow.support.RequestContextScope;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

/**
 * Đầu vào chung cho vòng đời phê duyệt chứng từ kho, được InvHeaderService gọi từ API hiện có.
 * <p><b>Phân công:</b> start gửi duyệt, cancel thu hồi yêu cầu, finish nhận quyết định từ workflow.
 * Submission/Cancellation xử lý gửi duyệt/hủy; ApprovalService xử lý quyết định hoàn tất.
 * Class này sở hữu thứ tự context, khóa và transaction cho cả ba đầu vào.</p>
 * <p>Triển khai WorkflowHandler cùng Audit để thống nhất contract; không dùng chung thuật toán khóa
 * hoặc điểm ghi dữ liệu vì Header còn tính tồn/tiền và release WMS. Không thêm transaction bao ngoài.</p>
 * <p><b>Start/cancel:</b> đọc snapshot để lập tập khóa, lấy khóa rồi mới mở transaction nghiệp vụ.
 * Start kiểm tra lại snapshot cần bảo vệ dưới khóa; cancel giữ guard riêng của luồng hủy.
 * Core và WMS dùng chung khóa phiếu/nguồn/tồn; commit hoặc rollback phải kết thúc trước khi nhả khóa.</p>
 * <p><b>Finish:</b> mở scope audit trước chờ khóa và chỉ đóng sau commit/rollback để callback JPA
 * đọc đúng company/người thao tác/thời gian. Khôi phục context cũ kể cả lỗi. Bộ điều phối không tự
 * save header; service nghiệp vụ hoặc posting/execution sở hữu lần ghi cuối của command.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderWorkflowHandler implements WorkflowHandler<InvHeader> {

    private final InvHeaderWorkflowLockService locks;
    private final TransactionTemplate transactions;
    private final InvHeaderSubmissionService submission;
    private final InvHeaderCancellationService cancellation;
    private final InvHeaderCompletionValidator completionValidator;
    private final InvHeaderApprovalService approvalService;

    /**
     * Gửi duyệt: khóa trước transaction, tái kiểm snapshot rồi giao SubmissionService chốt PENDING.
     */
    @Override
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
    @Override
    public InvHeader cancel(RequestContext context, Integer status, WorkflowRequest request) {
        Long id = Optional.ofNullable(request.getRootId()).orElse(0L);
        LockPlan plan = locks.planCancel(context, id);
        return locks.execute(plan, () -> transactions.execute(transaction -> {
            locks.validateLockedSnapshot(context, plan);
            return cancellation.cancel(context, status, request);
        }));
    }

    /**
     * Callback hoàn tất: audit bao cả chờ khóa/retry và commit, chỉ chạy nghiệp vụ sau kiểm lại snapshot dưới khóa.
     */
    @Override
    public void finish(RequestContext context, Integer status, WorkflowRequest request) {
        if (context == null || context.getCompanyId() == null || StringUtils.isBlank(context.getRequester())
                || request == null || status == null || request.getRootId() == null) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        try (RequestContextScope ignored = RequestContextScope.open(context)) {
            Long id = request.getRootId();
            if (CompareUtil.compare(id, 0L)) {
                throw new BusinessException(ValidationCode.invalid_request);
            }
            LockPlan plan = locks.plan(context, status, id);
            locks.execute(plan, () -> transactions.execute(transactionStatus -> {
                locks.validateLockedSnapshot(context, plan);
                InvHeaderDTO header = completionValidator.validate(context, status, id);
                approvalService.complete(context, status, header);
                // Nhánh đã chốt header cuối; tuyệt đối không lưu thêm ở bộ điều phối.
                return null;
            }));
        }
    }
}
