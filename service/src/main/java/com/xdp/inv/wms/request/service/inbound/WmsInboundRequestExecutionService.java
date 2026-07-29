package com.xdp.inv.wms.request.service.inbound;

import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Điều phối việc kiểm tra và cập nhật tiến độ giữa yêu cầu nhập kho REQ-GR với GR.
 *
 * <p>Tính tồn chính thức và tồn vị trí không nằm trong service này.</p>
 */
@Service
@RequiredArgsConstructor
public class WmsInboundRequestExecutionService {

    private final WmsInboundRequestValidator validator;

    private final WmsInboundRequestProgressUpdater progressUpdater;

    /** Kiểm tra GR có tham chiếu đúng yêu cầu nhập kho đã duyệt và còn số lượng. */
    @Transactional(readOnly = true)
    public void validateReference(
            RequestContext context,
            InvHeaderDTO header,
            List<InvTransactionDTO> transactions
    ) {
        validator.validateAndLoad(context, header, transactions);
    }

    /**
     * Kiểm tra tham chiếu và cập nhật REQ-GR trước khi batch tồn kho được commit.
     */
    @Transactional
    public void validateAndUpdateProgress(
            RequestContext context,
            InvHeaderDTO header,
            List<InvTransactionDTO> transactions
    ) {
        List<WmsRequestLine> requestLines = validator.validateAndLoad(
                context,
                header,
                transactions
        );

        if (!requestLines.isEmpty()) {
            progressUpdater.update(context, transactions, requestLines);
        }
    }
}
