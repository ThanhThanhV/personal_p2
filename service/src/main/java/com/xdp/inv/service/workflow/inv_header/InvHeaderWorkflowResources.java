package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.ItemWarehouseAllocationService;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Objects;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isWmsRequestGI;

/**
 * Các thao tác hoàn tài nguyên và đồng bộ dòng dùng chung cho hủy yêu cầu và callback không phê duyệt.
 * <p><b>GI:</b> GI trực tiếp hoàn allocation và Picking do chính GI sở hữu khi dùng local WMS;
 * GI từ REQ-GI chỉ trả claim của phiếu, giữ Picking nguồn để request còn có thể xuất tiếp.</p>
 * <p><b>Serial/GR-PO:</b> hủy serial nháp qua SerialFacade; cập nhật trạng thái các dòng GR-PO
 * bằng query batch trong cùng transaction, bỏ phiếu DOCUMENT-CANCEL theo nghiệp vụ hiện hành.</p>
 * <p>Caller chịu trách nhiệm guard trạng thái và mở transaction trước khi gọi. Các hàm ở đây có
 * tác động dữ liệu chi tiết/tài nguyên nhưng không save InvHeader; caller chốt đầu phiếu sau cùng.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderWorkflowResources {

    private final SerialFacade serialFacade;
    private final InvTransactionRepo invTransactionRepo;
    private final ObjectProvider<WmsTaskService> wmsTaskService;
    private final ObjectProvider<WmsGiExecutionPolicyService> wmsGiExecutionPolicyService;
    private final ObjectProvider<ItemWarehouseAllocationService> allocationService;

    /**
     * Hoàn nguồn đúng chủ sở hữu: GI trực tiếp hoàn phần của GI; GI từ REQ-GI chỉ trả claim, giữ Picking của request.
     */
    public void rollbackGoodsIssueReservation(
            RequestContext context,
            InvHeader entity
    ) {
        if (!Objects.equals(entity.getTransaction(), TransactionType.GI.getValue())) {
            return;
        }

        // GI trực tiếp sở hữu Picking của chính nó. GI từ REQ-GI chỉ trả claim;
        // Picking nguồn vẫn có thể được dùng cho GI khác của cùng request.
        if (!isWmsRequestGI(entity)
                && wmsGiExecutionPolicyService.getObject().requiresLocalPicking(context, entity)) {
            wmsTaskService.getObject().cancelPickingForGi(
                    context,
                    entity.getId(),
                    entity.getCode()
            );
        }

        if (isWmsRequestGI(entity)) {
            if (allocationService.getObject().isDoPickingGoodsIssue(context, entity)) {
                allocationService.getObject().cancelDoPickingGI(
                        context,
                        entity.getId()
                );
            } else {
                allocationService.getObject().cancelRequestGI(
                        context,
                        entity.getId()
                );
            }
        } else {
            allocationService.getObject().cancelAllocation(
                    context,
                    entity.getId()
            );
        }
    }

    public void cancelSerialDraft(RequestContext context, InvHeader header) {
        serialFacade.cancel(context, header);
    }

    /**
     * Đồng bộ trạng thái toàn bộ dòng GR-PO trong transaction caller trước lần ghi header cuối.
     */
    public void synchronizeGrPoTransactionStatus(RequestContext context, InvHeader header) {
        if (TransactionType.GR.getValue().equals(header.getTransaction())
                && TransactionType.GR_PO.getValue().equals(header.getTransType())
                && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType())) {
            // Cùng transaction với workflow: lỗi cập nhật dòng phải rollback đầu phiếu.
            invTransactionRepo.synchronizeGrPoStatus(context.getCompanyId(), header.getId(),
                    header.getStatus(), header.getModifiedDate() != null ? header.getModifiedDate() : Instant.now(),
                    context.getRequester());
        }
    }
}
