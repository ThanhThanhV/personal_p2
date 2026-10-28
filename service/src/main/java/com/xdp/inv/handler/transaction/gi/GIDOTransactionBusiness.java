package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

/** Gắn đúng tham chiếu DO lên dòng GI; số dư DO/giữ/tồn được chốt trên toàn phiếu trước commit. */
@Component
public class GIDOTransactionBusiness extends BaseGITransactionBusiness {

    private final GIDOTransactionHandler handler;

    public GIDOTransactionBusiness(GIDOTransactionHandler handler) {
        this.handler = handler;
    }

    @Override
    protected String generateCode(RequestContext context, InvHeader header) {
        return handler.generateCode(context, header);
    }

    @Override
    protected void afterProcess(
            RequestContext context,
            boolean showError,
            InvTransactionDTO inputDTO,
            InvTransactionDTO outputDTO,
            RefTransactionResponse refResponse,
            boolean ignoreUpdate,
            BigDecimal baseQuantity,
            String baseUnit,
            BigDecimal oldQuantity,
            String oldUnit,
            String oldItemCode,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // Chỉ dùng snapshot DO đã nạp batch. Không gọi nguồn trong vòng processRecord của business chung.
        String refCode = inputDTO.getRefCode();
        BaseTransactionDTO baseDTO = refCode == null ? null : refResponse.getBaseTransactionDTOMap().get(refCode);
        if (baseDTO == null || ObjectUtils.isEmpty(baseDTO.getRefHeaderCode())
                || (ObjectUtils.isNotEmpty(inputDTO.getRefHeaderCode())
                && !Objects.equals(inputDTO.getRefHeaderCode(), baseDTO.getRefHeaderCode()))) {
            ItemDTO item = inputDTO.getItemCode() == null ? null
                    : refResponse.getItemDTOMap().get(inputDTO.getItemCode());
            handleInfoMessages(showError, infoMessages, inputDTO.getCheckId(), "refHeaderCode",
                    ApplicationConstants.ValidationCode.gi_so_do_invalid,
                    inputDTO.getItemCode(), item == null ? inputDTO.getItemName() : item.getName(),
                    inputDTO.getRefHeaderCode(), inputDTO.getRefCode());
            return;
        }

        // Luôn cập nhật liên kết DO, kể cả nhánh ignoreUpdate của GI; không để dòng mới thiếu refId.
        outputDTO.setCode(null);
        outputDTO.setRefId(baseDTO.getRefId());
        outputDTO.setRefCode(baseDTO.getRefCode());
        outputDTO.setRefHeaderCode(baseDTO.getRefHeaderCode());
    }

    @Override
    public void processDelete(
            RequestContext context,
            InvHeader header,
            Set<Long> deleteIds,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // persistAll xóa chi tiết theo batch; validateBeforeCommit sẽ kiểm lại số dư DO trên ảnh sau xóa.
        // Lưu nháp không tác động giữ/tồn nên không nhả allocation tại từng dòng ở đây.
    }

}
