package com.xdp.inv.service.workflow.inv_header.handler;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowResources;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.shouldProcessBusinessCancel;

/**
 * Nhánh callback từ chối/hủy đối với chứng từ đang PENDING.
 * <p>Đọc lại entity đã detach và các dòng; dựa vào trạng thái cũ để hoàn reservation/claim,
 * hủy serial nháp và nhả usage PO của GR-PO khi phù hợp. Việc hoàn GI dùng WorkflowResources
 * chung với cancel-request để giữ cùng quy tắc sở hữu Picking/request.</p>
 * <p>Sau khi hoàn nguồn mới đặt trạng thái/audit, đồng bộ dòng GR-PO và writer.update một lần cuối.
 * Không chạy calculation đảo tồn của phiếu đã ghi sổ; phiếu ngoài PENDING bị guard trước khi xử lý.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderNonApprovalHandler implements InvHeaderCompletionHandler {

    private final InvHeaderDocumentReader documents;
    private final InvHeaderWorkflowResources resources;
    private final GrPoRefService grPoRefs;
    private final InvHeaderWriter headerWriter;

    @Override
    public void complete(RequestContext context, Integer status, InvHeaderDTO headerDTO) {
        Integer prevStatus = headerDTO.getStatus();
        if (!CompareUtil.compare(prevStatus, ApplicationConstants.STATUS_PENDING)) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }
        headerDTO.setStatus(status);
        headerDTO.setModifiedDate(Instant.now());
        InvHeader rejected = documents.findById(context, headerDTO.getId());
        List<InvTransaction> transactions = documents.findInvTransactions(context, headerDTO.getId());
        if (shouldProcessBusinessCancel(rejected, prevStatus, transactions)) {
            resources.rollbackGoodsIssueReservation(context, rejected);
        }
        resources.cancelSerialDraft(context, rejected);
        if (TransactionType.GR_PO.getValue().equals(rejected.getTransType())
                && !RefType.DOCUMENT_CANCEL.getValue().equals(rejected.getRefType())
                && Objects.equals(prevStatus, ApplicationConstants.STATUS_PENDING)) {
            grPoRefs.release(context, rejected);
        }
        rejected.setStatus(status);
        rejected.setUpdateBy(context.getRequester());
        rejected.setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now());
        resources.synchronizeGrPoTransactionStatus(context, rejected);
        headerWriter.update(context, rejected);
    }
}
