package com.xdp.inv.service.workflow.inv_header;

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

/**
 * Điều phối callback finish-request của InvHeader từ lúc nhận quyết định đến khi kết thúc transaction.
 * <p><b>Thứ tự:</b> kiểm tham số audit/callback, mở RequestContextScope, lập và lấy khóa;
 * bên trong khóa mới mở transaction, kiểm lại snapshot, validate nguồn và chạy đúng một handler.</p>
 * <p><b>Audit:</b> scope tồn tại qua lấy khóa/retry, xử lý JPA và commit để callback đọc được
 * company/người thao tác/thời gian trên thread hiện tại. Context cũ được khôi phục kể cả khi có lỗi.</p>
 * <p><b>Quyền ghi:</b> handler hoặc service posting/execution mà handler gọi sở hữu lần ghi header cuối.
 * Class này không gọi repository.save. Lỗi nghiệp vụ/commit được truyền ra; khóa chỉ nhả sau
 * commit/rollback, còn scope chỉ đóng sau toàn bộ lần gọi đồng bộ.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderCompletionService {

    private final InvHeaderWorkflowLockService lockService;
    private final TransactionTemplate transactionTemplate;
    private final InvHeaderCompletionValidator validator;
    private final InvHeaderCompletionHandlerFactory handlerFactory;

    /**
     * Xử lý một callback đồng bộ, giữ scope audit và khóa đến hết transaction; lỗi được truyền ra caller.
     */
    public void finish(RequestContext context, Integer status, WorkflowRequest request) {
        if (context == null || context.getCompanyId() == null || StringUtils.isBlank(context.getRequester())
                || request == null || status == null || request.getRootId() == null) {
            throw new BusinessException(ValidationCode.invalid_request);
        }
        // Scope bao cả lock/retry và commit: callback JPA của bảng khác vẫn đọc đúng audit trên thread.
        try (RequestContextScope ignored = RequestContextScope.open(context)) {
            Long id = request.getRootId();
            if (CompareUtil.compare(id, 0L)) {
                throw new BusinessException(ValidationCode.invalid_request);
            }
            LockPlan plan = lockService.plan(context, status, id);
            lockService.execute(plan, () -> transactionTemplate.execute(transactionStatus -> {
                lockService.validateLockedSnapshot(context, plan);
                InvHeaderDTO header = validator.validate(context, status, id);
                handlerFactory.select(context, status, header).complete(context, status, header);
                // Handler đã chốt header cuối nhánh; tuyệt đối không save thêm ở bộ điều phối.
                return null;
            }));
        }
    }
}
