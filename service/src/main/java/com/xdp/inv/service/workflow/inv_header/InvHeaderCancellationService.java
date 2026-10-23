package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.request.service.transfer.WmsTransferRequestExecutionService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.workflow.sdk.service.WorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isWmsRequestTransfer;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.shouldProcessBusinessCancel;

/**
 * Thu hồi yêu cầu duyệt và tài nguyên thuộc InvHeader trong transaction do workflow mở sẵn.
 * <p><b>Luồng xử lý:</b> xác thực trạng thái yêu cầu, đọc lại phiếu, khóa nguồn kiểm kê khi cần;
 * nhả usage PO/claim Transfer/task được phép hủy, rồi hoàn reservation và serial theo trạng thái cũ.</p>
 * <p><b>Ràng buộc:</b> giữ guard ADJ đã duyệt và Transfer WMS đã posted; hủy yêu cầu không tự bổ sung
 * nghiệp vụ đảo tồn. GI tham chiếu REQ-GI trả claim của GI, không hủy Picking thuộc request nguồn.</p>
 * <p><b>Điểm lưu:</b> phiếu NEW bỏ bước hủy workflow ngoài; các nhánh hợp lệ cùng đặt trạng thái,
 * đồng bộ dòng GR-PO rồi gọi writer.update tại một điểm cuối. MANDATORY giữ toàn bộ ghi DB trong
 * transaction của caller; bộ điều phối không lưu thêm sau khi hàm trả về.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderCancellationService {

    private final InvHeaderDocumentReader documents;
    private final InvHeaderWriter headerWriter;
    private final AdjustAuditTransactionBusiness adjustAuditTransactionBusiness;
    private final GrPoRefService grPoRefs;
    private final WmsTransferRequestExecutionService transferRequestExecutionService;
    private final WorkflowService workflowService;
    private final InvHeaderWorkflowResources resources;
    private final ObjectProvider<WmsTaskService> wmsTaskService;

    /**
     * Dựa vào trạng thái cũ để thu hồi đúng tài nguyên; NEW và phiếu đã gửi duyệt cùng đi qua một điểm chốt header.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public InvHeader cancel(
            RequestContext context,
            Integer status,
            WorkflowRequest request
    ) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        Integer processStatus = Optional.ofNullable(status).orElse(ApplicationConstants.STATUS_CANCELLED);

        // Chỉ nhận trạng thái hủy hợp lệ trước khi thu hồi claim hoặc tài nguyên kho.
        ValidateUtils.validateStatusCancel(processStatus);

        InvHeader entity = documents.findById(context, rootId);

        if (adjustAuditTransactionBusiness != null &&
                AdjustAuditTransactionBusiness.isAudit(entity.getType(), entity.getTransaction())) {
            adjustAuditTransactionBusiness.lockDocument(context, rootId);
            entity = documents.findById(context, rootId);
            adjustAuditTransactionBusiness.lockReference(context, entity);
        }

        // Giữ trạng thái ban đầu để phân biệt nhả tài nguyên nháp với đảo phiếu đã ghi sổ.
        Integer prevStatus = entity.getStatus();
        // Request hủy có thể phải chờ một request duyệt. Đọc lại dưới khóa rồi chặn phiếu đã ghi sổ;
        // chỉ WMS RELEASED còn được hủy vì chưa phát sinh calculation ghi tồn.
        if (prevStatus == null || (!Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING)
                .contains(prevStatus) && !entity.isReleasedGoodsIssue() && !entity.isReleasedTransfer())) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }
        if (TransactionType.GR_PO.getValue().equals(entity.getTransType())
                && !RefType.DOCUMENT_CANCEL.getValue().equals(entity.getRefType())
                && Objects.equals(prevStatus, ApplicationConstants.STATUS_PENDING)) {
            grPoRefs.release(context, entity);
        }

        // Reader đóng cursor trước khi các bước hủy tiếp tục đọc/ghi trong cùng transaction.
        List<InvTransaction> invTransactions = documents.findInvTransactions(context, entity.getId());

        if (isWmsRequestTransfer(entity)) {
            if (entity.isPostedTransfer()) {
                throw new BusinessException(
                        ValidationCode.inv_header_not_pending
                );
            }
            if (entity.isReleasedTransfer()) {
                wmsTaskService.getObject().cancelTransferForTrn(
                        context,
                        entity.getId(),
                        entity.getCode()
                );
                transferRequestExecutionService.cancelClaim(
                        context,
                        entity.getId()
                );
                entity.markWmsTransferExecutionState(
                        InvHeader.WMS_TRANSFER_CANCELLED
                );
            } else if (Set.of(
                    ApplicationConstants.STATUS_NEW,
                    ApplicationConstants.STATUS_PENDING
            ).contains(prevStatus)) {
                transferRequestExecutionService.cancelClaim(
                        context,
                        entity.getId()
                );
            }
        }

        boolean releasedGoodsIssue = entity.isReleasedGoodsIssue();
        if (releasedGoodsIssue || shouldProcessBusinessCancel(entity, prevStatus, invTransactions)) {
            // GI RELEASED chưa ghi sổ vẫn có reservation/Picking cần hoàn; guard NEW/PENDING cũ bỏ sót nhánh này.
            resources.rollbackGoodsIssueReservation(context, entity);
        }
        if (releasedGoodsIssue
                || Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING).contains(prevStatus)) {
            resources.cancelSerialDraft(context, entity);
        }

        if (!Objects.equals(entity.getStatus(), ApplicationConstants.STATUS_NEW)) {
            String entityName = StringUtils.toEntityName(InvHeader.class);
            String rootType = ApplicationConstants.WorkflowRootType.resolveFromTransType(
                    entity.getTransType(), entity.getTransaction());
            workflowService.cancelRequest(context, entity.getId(), entityName, rootType);
        }

        // NEW và PENDING cùng đi qua một điểm lưu cuối; NEW không có workflow ngoài để hủy.
        entity.setStatus(processStatus);
        resources.synchronizeGrPoTransactionStatus(context, entity);
        headerWriter.update(context, entity);

        return entity;
    }
}
