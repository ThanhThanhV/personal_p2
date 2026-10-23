package com.xdp.inv.service.workflow.inv_header.handler;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.header.posting.InvHeaderPostingService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Instant;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.markExecutionState;

/**
 * Nhánh APPROVED ghi sổ ngay cho chứng từ đã đủ điều kiện, sau khi factory xét các nhánh release.
 * <p>Đọc trạng thái trước xử lý và bắt buộc PENDING; đặt trạng thái kết quả trên DTO.
 * GI từ REQ-GI có local Picking được gắn marker POSTED trước khi chuyển sang PostingService.</p>
 * <p>PostingService kiểm kỳ/tài khoản, tính tồn/giá/tổng tiền và chốt writer cuối trong cùng
 * transaction. Handler chỉ chuẩn bị DTO, không save trạng thái trước calculation và không save lại sau đó.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderPostingHandler implements InvHeaderCompletionHandler {

    private final InvHeaderPostingService postingService;
    private final ObjectProvider<WmsGiExecutionPolicyService> wmsGiExecutionPolicyService;

    @Override
    public void complete(RequestContext context, Integer status, InvHeaderDTO headerDTO) {
        Integer prevStatus = headerDTO.getStatus();

        if (!CompareUtil.compare(headerDTO.getStatus(), ApplicationConstants.STATUS_PENDING)) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }
        headerDTO.setStatus(status);
        headerDTO.setModifiedDate(Instant.now());

        boolean postedRequestGi = TransactionType.GI.getValue().equals(headerDTO.getTransaction())
                && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(headerDTO.getRequestSourceType())
                && wmsGiExecutionPolicyService.getObject().requiresLocalPicking(context, headerDTO);
        if (postedRequestGi) {
            markExecutionState(headerDTO, InvHeader.WMS_GI_EXECUTION_STATE_KEY, InvHeader.WMS_GI_POSTED);
        }
        postingService.post(context, headerDTO, prevStatus);
    }
}
