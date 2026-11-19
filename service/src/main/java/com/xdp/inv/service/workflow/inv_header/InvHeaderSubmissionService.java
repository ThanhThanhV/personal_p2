package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.service.StockLimitService;
import com.xdp.inv.repository.custom.StockLimitHistoryCustomRepo;

import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import com.xdp.inv.handler.transaction.gi.material.GIMaterialTransactionHandler;
import com.xdp.inv.handler.transaction.gr.material.GRMaterialTransactionHandler;
import com.xdp.inv.handler.transaction.gr.product.GRProdTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.ItemWarehouseAllocationService;
import com.xdp.inv.service.ReceiptExpiryService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.header.InventoryTransactionTime;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.wms.request.service.transfer.WmsTransferRequestExecutionService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.workflow.sdk.service.WorkflowService;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isGiMaterial;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isGrMaterial;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isGrProd;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isWmsRequestGI;

/**
 * Thực hiện gửi duyệt InvHeader sau khi bộ điều phối đã chuẩn bị khóa và mở transaction.
 * <p><b>Luồng xử lý:</b> đọc lại phiếu, khóa/kiểm nguồn kiểm kê nếu có, kiểm trường bắt buộc và NEW;
 * chốt cấu hình WMS, kiểm kỳ mở, chuẩn hóa dòng REQ-GI và đối soát dòng/nguồn/LSX theo batch.
 * Sau đó chuẩn bị serial, giữ tồn hoặc claim nguồn, gửi usage PO nếu cần rồi gọi workflow ngoài.</p>
 * <p><b>Chốt dữ liệu:</b> khi các bước trên thành công mới đặt PENDING, đồng bộ dòng GR-PO và gọi
 * InvHeaderWriter.update một lần cuối. Gửi duyệt không chạy calculation ghi sổ tồn kho.</p>
 * <p><b>Transaction:</b> MANDATORY buộc caller có transaction; không gọi trực tiếp từ controller.
 * Lỗi được truyền về biên transaction. Các lời gọi workflow/PO giữ cơ chế tích hợp, bù trừ hiện hành;
 * rollback DB không tự biến lời gọi HTTP thành transaction phân tán.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InvHeaderSubmissionService {

    private final InvHeaderDocumentReader documents;
    private final InvHeaderSubmissionValidator validator;
    private final InvHeaderWorkflowSnapshotService snapshots;
    private final InvHeaderWorkflowResources resources;
    private final InvHeaderWriter headerWriter;
    private final InvTransactionRepo invTransactionRepo;
    private final AdjustAuditTransactionBusiness adjustAuditTransactionBusiness;
    private final SupportService supportService;
    private final SerialFacade serialFacade;
    private final WmsTransferRequestExecutionService transferRequestExecutionService;
    private final GrPoRefService grPoRefs;
    private final ReceiptExpiryService receiptExpiryService;
    private final WorkflowService workflowService;
    private final ObjectProvider<ItemWarehouseAllocationService> allocationService;
    private final ObjectProvider<WmsGiExecutionPolicyService> wmsGiExecutionPolicyService;
    private final ObjectProvider<GIMaterialTransactionHandler> giMaterialTransactionHandlerProvider;
    private final ObjectProvider<GRMaterialTransactionHandler> grMaterialTransactionHandlerProvider;
    private final ObjectProvider<GRProdTransactionHandler> grProdTransactionHandlerProvider;
    private final HistoricalStockValidator historicalStockValidator;
    private final InventoryDocumentValidator inventoryDocumentValidator;

    private final StockLimitService stockLimits;

    /**
     * Chạy trong transaction đã có; mọi validation/claim/workflow phải xong trước writer.update ở cuối hàm.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public InvHeader submit(RequestContext context, Long id) {
        InvHeader invHeader = documents.findById(context, id);
        if (adjustAuditTransactionBusiness != null &&
                AdjustAuditTransactionBusiness.isAudit(invHeader.getType(), invHeader.getTransaction())) {
            adjustAuditTransactionBusiness.lockDocument(context, id);
            invHeader = documents.findById(context, id);
            adjustAuditTransactionBusiness.validatePersisted(context, invHeader);
        }
        validator.validateHeader(context, invHeader);

        if (!Objects.equals(invHeader.getStatus(), ApplicationConstants.STATUS_NEW)) {
            throw new BusinessException(ValidationCode.inv_header_not_init);
        }

        // Nháp GI/ADJ/TRANSFER cũ còn 00:00 dùng chung giờ khi kiểm tồn và ghi cuối; GR giữ nguyên giờ nguồn.
        if (!RefType.DOCUMENT_CANCEL.getValue().equalsIgnoreCase(invHeader.getRefType())) {
            invHeader.setTransDate(InventoryTransactionTime.fillMidnight(
                    invHeader.getTransDate(), Instant.now(), invHeader.getTransaction()));
        }

        // Kiểm ngưỡng hiện tại và ghi lịch sử trong transaction; lỗi bước sau rollback cùng phiếu.
        stockLimits.validateDocument(context, invHeader);
        stockLimits.record(context, invHeader, StockLimitHistoryCustomRepo.SUBMIT);

        // Kiểm lại toàn phiếu GR: catalog/binding/phạm vi lô thủ công và chốt HSD trước snapshot WMS,
        // serial/workflow và lần ghi Header PENDING cuối; không dồn lỗi đến callback finish-request.
        receiptExpiryService.validateDraft(context, invHeader, false, true);
        snapshots.freeze(context, invHeader);

        // Chặn kỳ đã khóa trước khi thay đổi claim, serial hoặc gọi workflow ngoài.
        supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, invHeader.getTransDate());

        if (isWmsRequestGI(invHeader) && !allocationService.getObject().isDoPickingGoodsIssue(context, invHeader)) {
            List<InvTransaction> transactions = documents.findInvTransactions(context, invHeader.getId());
            allocationService.getObject().normalizeRequestGiStorageEntities(
                    context,
                    transactions
            );
            invTransactionRepo.saveAll(transactions);
        }

        // Đối soát dòng hàng và nguồn tham chiếu theo batch trước khi giữ tồn.
        validator.validateTransaction(context, invHeader);
        validator.validateInboundRequestReference(context, invHeader);

        // Đọc lại cấu hình và toàn bộ dòng đã lưu trước serial/claim/API workflow. Kiểm tồn
        // item_site cộng dồn theo cấp giá, không dựa vào việc từng kho/lô riêng lẻ còn đủ.
        invTransactionRepo.flush();
        inventoryDocumentValidator.validate(context, InventoryDocumentValidator.Document.of(invHeader));

        // Kiểm ngày và toàn bộ phân bổ trước serial/claim/workflow. Dùng cùng guard với lưu/import/phê duyệt.
        HistoricalStockValidator.Document stockDocument = HistoricalStockValidator.Document.of(invHeader);
        if (stockDocument.consumesStock()) {
            historicalStockValidator.validate(context, stockDocument);
        }

        // Phiếu đảo phải hợp lệ với chứng từ nguồn trước khi gửi duyệt.
        validator.checkCancelDocument(context, invHeader);

        // Các handler sản xuất riêng đang ngừng đăng ký; giữ luồng GR/GI thường khi không có bean.
        InvHeader productionHeader = invHeader;
        if (isGiMaterial(invHeader)) {
            giMaterialTransactionHandlerProvider.ifAvailable(
                    handler -> handler.validatePersisted(context, productionHeader));
        }
        if (isGrMaterial(invHeader)) {
            grMaterialTransactionHandlerProvider.ifAvailable(
                    handler -> handler.validatePersisted(context, productionHeader));
        }
        if (isGrProd(invHeader)) {
            grProdTransactionHandlerProvider.ifAvailable(
                    handler -> handler.validatePersisted(context, productionHeader));
        }

        // Lấy chính sách Item hiện tại và chốt serial nháp trước khi chuyển sang PENDING.
        serialFacade.prepareForSubmission(context, invHeader);

        // GI từ request chỉ claim phần đã giữ; GI trực tiếp mới tạo phần giữ của chính phiếu.
        if (Objects.equals(invHeader.getTransaction(), TransactionType.GI.getValue())) {
            if (allocationService.getObject().isDoPickingGoodsIssue(context, invHeader)) {
                allocationService.getObject().claimDoPickingGI(context, invHeader);
            } else if (ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                    .equals(invHeader.getRequestSourceType())) {
                allocationService.getObject().claimRequestGI(
                        context,
                        invHeader,
                        wmsGiExecutionPolicyService.getObject().requiresLocalPicking(context, invHeader)
                );
            } else {
                allocationService.getObject().processGI(context, invHeader);
            }
        }

        // TRANSFER V2: claim request WMS (nếu có) và kiểm tra lại tồn dưới multi-lock bên ngoài.
        if (Objects.equals(invHeader.getTransaction(), TransactionType.TRANSFER.getValue())) {
            transferRequestExecutionService.claim(context, invHeader);
            validator.validatePendingLotAvailableForTransfer(context, invHeader);
        }

        String entity = StringUtils.toEntityName(InvHeader.class);
        String rootType = ApplicationConstants
                .WorkflowRootType
                .resolveFromTransType(invHeader.getTransType(), invHeader.getTransaction());

        Map<String, Object> variables = MapUtils.processMapperData(JsonObject.mapFrom(invHeader).getMap());
        // PO phải nhận usage trước workflow; GrPoRefService quản lý bù trừ nếu transaction kho lỗi.
        if (TransactionType.GR_PO.getValue().equals(invHeader.getTransType())
                && !RefType.DOCUMENT_CANCEL.getValue().equals(invHeader.getRefType())) {
            grPoRefs.submit(context, invHeader);
        }
        workflowService.startRequest(context, invHeader.getId(), entity, rootType, invHeader.getCode(), variables);
        invHeader.setStatus(ApplicationConstants.STATUS_PENDING);
        invHeader.setModifiedDate(Instant.now());
        resources.synchronizeGrPoTransactionStatus(context, invHeader);
        // Điểm ghi đầu phiếu duy nhất: snapshot, trạng thái và audit đi cùng một lần UPDATE.
        InvHeader savedHeader = headerWriter.update(context, invHeader);
        log.info("---> InvHeaderService.startRequest() ---> Saved pending | companyId={} headerId={} " +
                        "headerCode={} status={}",
                context.getCompanyId(), savedHeader.getId(), savedHeader.getCode(), savedHeader.getStatus());
        return savedHeader;
    }
}
