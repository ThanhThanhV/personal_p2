package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import com.xdp.inv.handler.transaction.gi.material.GIMaterialTransactionHandler;
import com.xdp.inv.handler.transaction.gr.material.GRMaterialTransactionHandler;
import com.xdp.inv.handler.transaction.gr.product.GRProdTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Objects;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isGiMaterial;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isGrMaterial;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isGrProd;

/**
 * Đối soát lại nguồn nghiệp vụ trong transaction finish trước khi chọn handler hoàn tất.
 * <p><b>Luồng:</b> đọc DTO có cấu hình workflow; xử lý kết quả phê duyệt GR-PO, khóa/kiểm tham chiếu
 * kiểm kê, rồi kiểm lại GI-MATERIAL, GR-MATERIAL hoặc GR-PROD khi duyệt phiếu còn PENDING.</p>
 * <p>Nguồn kiểm kê được đọc lại sau khóa để guard dùng trạng thái hiện tại. Các validation sản xuất
 * dùng handler hiện hữu để không nhân đôi công thức commitment/BOM hoặc hạn mức nhập/xuất.</p>
 * <p>Class có gọi service nghiệp vụ/PO và lấy khóa tham chiếu, không phải validator chỉ đọc trong RAM.
 * Caller phải giữ transaction và thứ tự khóa hiện hành. Kết quả là DTO cho handler; không save header ở đây.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderCompletionValidator {

    private final InvHeaderDocumentReader documents;
    private final GrPoRefService grPoRefs;
    private final AdjustAuditTransactionBusiness adjustAuditTransactionBusiness;
    private final ObjectProvider<GIMaterialTransactionHandler> giMaterialTransactionHandlerProvider;
    private final ObjectProvider<GRMaterialTransactionHandler> grMaterialTransactionHandlerProvider;
    private final ObjectProvider<GRProdTransactionHandler> grProdTransactionHandlerProvider;
    private final InvHeaderSubmissionValidator quantityValidator;
    private final InventoryDocumentValidator inventoryDocumentValidator;

    /**
     * Đối soát PO/kiểm kê/LSX trong transaction và trả DTO mới nhất dùng cho nhánh hoàn tất.
     */
    public InvHeaderDTO validate(RequestContext context, Integer status, Long id) {
        InvHeaderDTO headerDTO = documents.getById(context, id);
        if (ApplicationConstants.STATUS_APPROVED.equals(status)
                && ApplicationConstants.STATUS_PENDING.equals(headerDTO.getStatus())) {
            // Kiểm cấu hình hiện tại dưới khóa finish, trước callback PO và mọi bước ghi sổ.
            // Chỉ kiểm lượng nhập; không tính lại snapshot đã lưu hoặc chạy policy trên migrate lịch sử.
            quantityValidator.validateQuantitiesForApproval(context, headerDTO);
            // PENDING chưa ghi sổ: kiểm lại tồn/cấp giá dưới khóa finish trước calculation và callback PO.
            inventoryDocumentValidator.validate(context, InventoryDocumentValidator.Document.of(headerDTO));
        }
        if (Objects.equals(status, ApplicationConstants.STATUS_APPROVED)
                && ApplicationConstants.STATUS_PENDING.equals(headerDTO.getStatus())
                && TransactionType.GR_PO.getValue().equals(headerDTO.getTransType())
                && !RefType.DOCUMENT_CANCEL.getValue().equals(headerDTO.getRefType())) {
            // Callback lặp sau khi phiếu đã chốt không được đăng ký báo rollback và ghi đè kết quả PO thành công.
            grPoRefs.reportApprovalResult(context, documents.findById(context, id));
        }
        if (adjustAuditTransactionBusiness != null &&
                AdjustAuditTransactionBusiness.isAudit(headerDTO.getType(), headerDTO.getTransaction())) {
            AdjustAuditTransactionBusiness.validateCompletionStatus(status);
            adjustAuditTransactionBusiness.lockDocument(context, id);
            InvHeader auditHeader = documents.findById(context, id);
            if (ApplicationConstants.STATUS_APPROVED.equals(status)) {
                adjustAuditTransactionBusiness.validatePersisted(context, auditHeader);
            } else {
                adjustAuditTransactionBusiness.lockReference(context, auditHeader);
            }
            headerDTO = documents.getById(context, id);
        }

        if (ApplicationConstants.STATUS_APPROVED.equals(status)
                && isGiMaterial(headerDTO)
                && ApplicationConstants.STATUS_PENDING.equals(headerDTO.getStatus())) {
            // Handler sản xuất riêng tạm ngừng đăng ký; không gọi MRP khi đi luồng GR/GI thường.
            giMaterialTransactionHandlerProvider.ifAvailable(handler -> handler.validatePersisted(
                    context, documents.findById(context, id)));
        }
        if (ApplicationConstants.STATUS_APPROVED.equals(status)
                && isGrMaterial(headerDTO)
                && ApplicationConstants.STATUS_PENDING.equals(headerDTO.getStatus())) {
            grMaterialTransactionHandlerProvider.ifAvailable(handler -> handler.validatePersisted(
                    context, documents.findById(context, id)));
        }
        if (ApplicationConstants.STATUS_APPROVED.equals(status)
                && isGrProd(headerDTO)
                && ApplicationConstants.STATUS_PENDING.equals(headerDTO.getStatus())) {
            // Không bắt contract LSX cấp dòng khi GR-PROD đang dùng handler nhập kho thường.
            grProdTransactionHandlerProvider.ifAvailable(handler -> handler.validatePersisted(
                    context, documents.findById(context, id)));
        }

        return headerDTO;
    }
}
