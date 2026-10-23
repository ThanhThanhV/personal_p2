package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.execution.InvHeaderExecutionService;
import com.xdp.inv.service.workflow.inv_header.handler.GoodsIssueReleaseHandler;
import com.xdp.inv.service.workflow.inv_header.handler.InvHeaderCompletionHandler;
import com.xdp.inv.service.workflow.inv_header.handler.InvHeaderNonApprovalHandler;
import com.xdp.inv.service.workflow.inv_header.handler.InvHeaderPostingHandler;
import com.xdp.inv.service.workflow.inv_header.handler.TransferReleaseHandler;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Chọn cách hoàn tất chứng từ bằng điều kiện nghiệp vụ tường minh, không dựa vào thứ tự bean Spring.
 * <p><b>Thứ tự chọn:</b> quyết định khác APPROVED đi vào hoàn tài nguyên; APPROVED ưu tiên Transfer
 * cần task WMS, tiếp đến GI trực tiếp cần local Picking, cuối cùng là nhánh ghi sổ.</p>
 * <p>Release phải được xét trước guard PENDING của posting để callback lặp trên phiếu đã release/posted
 * vẫn theo cơ chế nhận diện trạng thái của execution. GI từ REQ-GI đi theo posting của nguồn đã Picking.</p>
 * <p>Nhánh Transfer giữ header vừa đọc trong closure cục bộ và truyền cho release để tránh query lại
 * chỉ nhằm chọn route. Không lưu snapshot vào field singleton và không ghi header tại factory.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderCompletionHandlerFactory {

    private final InvHeaderDocumentReader documents;
    private final InvHeaderExecutionService executionService;
    private final InvHeaderPostingHandler posting;
    private final GoodsIssueReleaseHandler goodsIssueRelease;
    private final TransferReleaseHandler transferRelease;
    private final InvHeaderNonApprovalHandler nonApproval;
    private final ObjectProvider<WmsGiExecutionPolicyService> wmsGiExecutionPolicyService;

    /**
     * Chọn handler theo quyết định và nguồn/execution; ưu tiên release để giữ cơ chế xử lý callback lặp.
     */
    public InvHeaderCompletionHandler select(RequestContext context, Integer status, InvHeaderDTO header) {
        if (!ApplicationConstants.STATUS_APPROVED.equals(status)) {
            return nonApproval;
        }
        InvHeader current = documents.findById(context, header.getId());
        if (executionService.requiresTransferTask(context, current)) {
            // Giữ snapshot vừa dùng để chọn route trong closure cục bộ, tránh query header thêm lần nữa.
            return (requestContext, completionStatus, dto) -> transferRelease.release(requestContext, current);
        }
        if (TransactionType.GI.getValue().equals(header.getTransaction())
                && wmsGiExecutionPolicyService.getObject().requiresLocalPicking(context, header)
                && !ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(header.getRequestSourceType())) {
            return goodsIssueRelease;
        }
        return posting;
    }
}
