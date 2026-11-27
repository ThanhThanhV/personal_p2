package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.service.StockLimitService;
import com.xdp.inv.repository.custom.StockLimitHistoryCustomRepo;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.header.execution.InvHeaderExecutionService;
import com.xdp.inv.service.header.posting.InvHeaderPostingService;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.markExecutionState;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.shouldProcessBusinessCancel;

/**
 * Xử lý kết quả phê duyệt Header tại một nơi: từ chối/hủy, release WMS hoặc ghi sổ ngay.
 * <p>InvHeaderWorkflowHandler đã lấy khóa, mở transaction, kiểm snapshot và nguồn trước khi gọi complete.
 * Service xử lý quyết định hoàn tất, không phải đầu vào WorkflowHandler thứ hai. Các nhánh dùng điều kiện
 * nghiệp vụ trực tiếp; không dùng factory hay các bean chỉ chuyển tiếp.</p>
 * <p>Release phải được xét trước guard PENDING: callback lặp trên WMS RELEASED/POSTED được execution
 * nhận biết bằng marker. Core ghi sổ và callback không duyệt bắt buộc còn PENDING để không xử lý hai lần.</p>
 * <p>Mỗi nhánh chỉ có một điểm chốt header: từ chối dùng writer.update, release giao cho execution,
 * ghi sổ giao cho posting sau khi tính tồn/giá/tổng tiền. Không save đầu phiếu trước hoặc sau posting.
 * Lỗi truyền về InvHeaderWorkflowHandler để rollback; service không tự mở transaction hoặc retry nghiệp vụ.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderApprovalService {

    private final InvHeaderDocumentReader documents;
    private final InvHeaderExecutionService executionService;
    private final InvHeaderPostingService postingService;
    private final InvHeaderWorkflowResources resources;
    private final GrPoRefService grPoRefs;
    private final InvHeaderWriter headerWriter;
    private final ObjectProvider<WmsGiExecutionPolicyService> wmsGiExecutionPolicyService;
    private final HistoricalStockValidator historicalStockValidator;

    private final StockLimitService stockLimits;

    /**
     * Hoàn tất đúng một nhánh trong transaction và tập khóa của caller.
     */
    public void complete(RequestContext context, Integer status, InvHeaderDTO header) {
        if (!ApplicationConstants.STATUS_APPROVED.equals(status)) {
            reject(context, status, header);
            return;
        }

        InvHeader current = documents.findById(context, header.getId());
        stockLimits.validateDocument(context, current);
        stockLimits.record(context, current, StockLimitHistoryCustomRepo.APPROVE);
        if (executionService.requiresTransferTask(context, current)) {
            if (ApplicationConstants.STATUS_PENDING.equals(current.getStatus())) {
                historicalStockValidator.validate(context, HistoricalStockValidator.Document.of(current));
            }
            // Dùng ngay entity vừa đọc để release Transfer, không query lại chỉ vì chuyển tầng.
            executionService.releaseTransferForExecution(context, current);
            return;
        }

        // Chốt chính sách một lần trong nhánh này; GI từ REQ-GI đã Picking nên đi thẳng posting.
        boolean localPicking = TransactionType.GI.getValue().equals(header.getTransaction())
                && wmsGiExecutionPolicyService.getObject().requiresLocalPicking(context, header);
        boolean requestGoodsIssue = ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(header.getRequestSourceType());
        if (localPicking && !requestGoodsIssue) {
            if (ApplicationConstants.STATUS_PENDING.equals(current.getStatus())) {
                historicalStockValidator.validate(context, HistoricalStockValidator.Document.of(current));
            }
            executionService.releaseGoodsIssueForPicking(context, header.getId());
            return;
        }
        post(context, status, header, localPicking && requestGoodsIssue);
    }

    /**
     * Chuẩn bị trạng thái/marker trong RAM, rồi posting tính tồn/tổng tiền và ghi đầu phiếu cuối.
     */
    private void post(RequestContext context, Integer status, InvHeaderDTO header, boolean postedRequestGi) {
        Integer previousStatus = requirePending(header);
        header.setStatus(status);
        header.setModifiedDate(Instant.now());
        if (postedRequestGi) {
            markExecutionState(header, InvHeader.WMS_GI_EXECUTION_STATE_KEY, InvHeader.WMS_GI_POSTED);
        }
        postingService.post(context, header, previousStatus);
    }

    /**
     * Hoàn tài nguyên của phiếu PENDING trước khi chốt trạng thái từ chối/hủy; không đảo tồn đã ghi sổ.
     */
    private void reject(RequestContext context, Integer status, InvHeaderDTO header) {
        Integer previousStatus = requirePending(header);
        header.setStatus(status);
        header.setModifiedDate(Instant.now());
        InvHeader rejected = documents.findById(context, header.getId());
        List<InvTransaction> transactions = documents.findInvTransactions(context, header.getId());
        if (shouldProcessBusinessCancel(rejected, previousStatus, transactions)) {
            resources.rollbackGoodsIssueReservation(context, rejected);
        }
        resources.cancelSerialDraft(context, rejected);
        if (TransactionType.GR_PO.getValue().equals(rejected.getTransType())
                && !RefType.DOCUMENT_CANCEL.getValue().equals(rejected.getRefType())) {
            grPoRefs.release(context, rejected);
        }
        rejected.setStatus(status);
        rejected.setUpdateBy(context.getRequester());
        rejected.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        resources.synchronizeGrPoTransactionStatus(context, rejected);
        headerWriter.update(context, rejected);
    }

    /**
     * Guard chung chỉ dành cho nhánh cần PENDING; release WMS được xét riêng trước guard này.
     */
    private Integer requirePending(InvHeaderDTO header) {
        if (!CompareUtil.compare(header.getStatus(), ApplicationConstants.STATUS_PENDING)) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }
        return header.getStatus();
    }
}
