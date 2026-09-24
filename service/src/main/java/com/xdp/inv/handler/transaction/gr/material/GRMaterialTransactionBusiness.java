package com.xdp.inv.handler.transaction.gr.material;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.gr.BaseGRTransactionBusiness;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Business handler cua GR-MATERIAL.
 *
 * <p>Lop nay tai su dung toan bo quy trinh tao dong GR, resolve item, site,
 * warehouse, location, lot va accounting. Phan doi soat MRP duoc dat trong
 * GRMaterialTransactionHandler de chay sau khi da co trang thai phieu cuoi cung.</p>
 */
public class GRMaterialTransactionBusiness extends BaseGRTransactionBusiness {

    private final GRMaterialTransactionHandler handler;

    GRMaterialTransactionBusiness(GRMaterialTransactionHandler handler) {
        this.handler = handler;
    }

    @Override
    protected String generateCode(RequestContext context, InvHeader header) {
        return handler.generateCode(context, header);
    }

    // Nhap tra khong co logic tru ton; calculation cua GR se cong ton khi ghi so.
    @Override
    protected void afterProcess(
            RequestContext context,
            boolean showError,
            InvTransactionDTO input,
            InvTransactionDTO output,
            RefTransactionResponse ref,
            ItemDTO item,
            BigDecimal oldQty,
            String oldUnit,
            String oldCode,
            Map<Long, List<InfoMessageDTO>> messages) {
        // Khong can xu ly them tai day.
    }

    @Override
    public void processDelete(
            RequestContext context,
            InvHeader header,
            Set<Long> ids,
            RefTransactionResponse ref,
            Map<Long, List<InfoMessageDTO>> messages) {
        // BaseGRTransactionHandler da xu ly xoa dong trong cung transaction.
    }
}
