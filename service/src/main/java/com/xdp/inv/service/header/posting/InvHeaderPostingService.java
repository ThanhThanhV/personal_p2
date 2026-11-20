package com.xdp.inv.service.header.posting;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.handler.cancel_document.DocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentHandlerFactory;
import com.xdp.inv.handler.cancel_document.process.CancellationExecutionContext;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.handler.sync_calculation.gi.PickingGICalculationHandler;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.GiDoReferenceService;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.ItemWarehouseAllocationService;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.PrdInvRefService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Thực hiện ghi sổ chứng từ kho, dùng chung cho workflow, callback execution và các bước POS/BOM.
 * <p><b>Luồng post:</b> kiểm kỳ mở/tài khoản, xử lý phiếu đảo qua DocumentHandler hoặc gọi calculation
 * phù hợp cho Core/Picking; hoàn tất ledger/claim/task và tham chiếu sản xuất, rồi chốt header cuối
 * với trạng thái, marker và tổng tiền đã tính. GL được đăng ký chạy sau commit ở nhánh thông thường.</p>
 * <p><b>Quyền ghi:</b> phiếu thường đi qua InvHeaderWriter.post một lần cuối; DOCUMENT-CANCEL để
 * cơ chế hủy chứng từ sở hữu lần ghi, không post header thêm. Caller không save DTO trước/sau post.</p>
 * <p><b>POS/BOM:</b> postForPos dùng post rồi flush/clear để bước kế tiếp đọc tồn JDBC mới.
 * calculateOnlyForPos tính và chốt dữ liệu nhưng giữ cơ chế không đồng bộ GL; cờ ThreadLocal
 * được remove trong finally, kể cả khi lỗi, để không ảnh hưởng request tái sử dụng thread.</p>
 * <p>Mọi entry ghi sổ yêu cầu transaction có sẵn bằng MANDATORY. Lỗi được truyền về caller để
 * rollback; log bước xử lý lưu bằng cơ chế độc lập hiện hữu. ObjectProvider giữ dependency lazy
 * của factory/service, tránh khởi tạo vòng qua facade.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InvHeaderPostingService {

    private final SupportService supportService;
    private final AccountUsageValidator accountUsageValidator;
    private final PrdInvRefService prdInvRefService;
    private final InvHeaderWriter headerWriter;
    private final EntityManager entityManager;
    private final ObjectProvider<InvAccountingService> invAccountingService;
    private final ObjectProvider<CalculationHandlerFactory> calculationHandlerFactory;
    private final ObjectProvider<DocumentHandlerFactory> documentHandlerFactory;
    private final ObjectProvider<WmsGiExecutionPolicyService> wmsGiExecutionPolicyService;
    private final ObjectProvider<WmsTaskService> wmsTaskService;
    private final ObjectProvider<ItemWarehouseAllocationService> allocationService;
    private final ObjectProvider<LogSyncDataService> logSyncDataService;
    private final ObjectProvider<IntegrationService> integrationService;
    private final GiDoReferenceService doReferences;

    /**
     * Ghi sổ trong transaction POS/BOM của caller rồi flush/clear để bước sau không đọc tồn cũ từ JPA L1 cache.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void postForPos(RequestContext context, InvHeaderDTO header, Integer previousStatus,
                           Set<String> accountCodes) {
        post(context, header, previousStatus, accountCodes);
        // Bước POS/BOM kế tiếp phải đọc được tồn vừa ghi JDBC trong cùng transaction của caller.
        entityManager.flush();
        entityManager.clear();
    }

    public Set<String> validateApprovalPostingAccounts(
            RequestContext context,
            InvHeaderDTO headerDTO,
            String source
    ) {
        return validateApprovalPostingAccounts(context, headerDTO, source, null);
    }

    public Set<String> validateApprovalPostingAccounts(
            RequestContext context,
            InvHeaderDTO headerDTO,
            String source,
            Set<String> preloadedPostableAccountCodes
    ) {
        List<AccountResponse> accounts =
                invAccountingService.getObject().getInvAccountByHeader(context, headerDTO.getId());
        if (accounts.isEmpty()) {
            return preloadedPostableAccountCodes == null
                    ? Set.of()
                    : preloadedPostableAccountCodes;
        }
        Set<String> postableAccountCodes = preloadedPostableAccountCodes == null
                ? accountUsageValidator.loadPostableAccountCodes(context, source)
                : preloadedPostableAccountCodes;
        accountUsageValidator.validateCodes(
                context,
                accounts.stream()
                        .map(AccountResponse::getAccounting)
                        .toList(),
                postableAccountCodes,
                source
        );
        return postableAccountCodes;
    }

    /**
     * Chạy calculation và chốt đầu phiếu trong transaction có sẵn; phiếu đảo để DocumentHandler sở hữu lần ghi.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void post(RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus) {
        post(context, headerDTO, prevStatus, null);
    }

    /**
     * Chạy calculation và chốt đầu phiếu trong transaction có sẵn; phiếu đảo để DocumentHandler sở hữu lần ghi.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void post(
            RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus,
            Set<String> preloadedPostableAccountCodes
    ) {
        String transaction = headerDTO.getTransaction();
        String refType = headerDTO.getRefType();
        boolean isCancelDocument = ValidateUtils.isCancelDocument(transaction, refType);
        String code = headerDTO.getCode();
        Long id = headerDTO.getId();

        // Ghi log cho lần ghi sổ; lỗi nghiệp vụ được giữ nguyên để transaction rollback.
        Instant start = Instant.now();
        String method = "InvHeaderService.finishRequest() ---> Type: " + transaction;
        LogSyncData logSyncData =
                LogSyncData.of(context, code, method, transaction, ApplicationConstants.LogSyncDataStatus.INIT.name());
        boolean hasError = false;
        try {
            // Kiểm DO/SO/tồn lần cuối trước calculation; chưa ghi usage SO ở đây vì kho có thể còn bị từ chối.
            GiDoReferenceService.DoIssuePlan doIssuePlan =
                    !isCancelDocument && doReferences.supportsDoReference(context, headerDTO)
                    ? doReferences.validateDoReferenceForPosting(context, headerDTO)
                    : GiDoReferenceService.DoIssuePlan.empty();

            // Chặn kỳ đã khóa trước khi ghi tồn và hạch toán.
            supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, headerDTO.getTransDate());

            Set<String> postableAccountCodes = validateApprovalPostingAccounts(
                    context, headerDTO, "InvHeaderService.processSync",
                    preloadedPostableAccountCodes);

            if (isCancelDocument) {
                DocumentHandler handler = documentHandlerFactory.getObject().get(transaction);
                handler.approved(context, List.of(headerDTO));
            } else {
                // TRANSFER cũng phải đi qua calculation bên dưới: callback mới
                // đổi status trên DTO, chưa ghi tồn kho hay trạng thái xuống DB.
                boolean requestPickingGoodsIssue = TransactionType.GI.getValue().equals(transaction)
                        && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                        .equals(headerDTO.getRequestSourceType())
                        && wmsGiExecutionPolicyService.getObject().requiresLocalPicking(context, headerDTO);
                if (requestPickingGoodsIssue) {
                    // GI này tham chiếu lượng đã Picking từ REQ-GI. Việc đủ hàng phải được
                    // xác nhận bằng issue-link/execution, không tìm lại tồn tự do của GI cũ.
                    wmsTaskService.getObject().validatePickingCompletedForGi(context, code);
                } else if (TransactionType.GI.getValue().equals(transaction)
                        && wmsGiExecutionPolicyService.getObject().requiresLocalPicking(context, headerDTO)) {
                    wmsTaskService.getObject().validatePickingCompletedForGi(context, code);
                }

                calculateApprovedDocumentOnce(
                        calculationHandlerFactory.getObject(),
                        context,
                        transaction,
                        prevStatus,
                        headerDTO,
                        requestPickingGoodsIssue
                );
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        try {
                            integrationService.getObject()
                                    .syncErpGL(context, id, postableAccountCodes);
                        } catch (Exception e) {
                            log.error("---> processSync afterCommit GL sync FAILED. headerId={}: {}", id,
                                    e.getMessage());
                        }
                    }
                });

                if (requestPickingGoodsIssue) {
                    // Chỉ nhánh GI từ REQ-GI/Picking dispatch tồn vật lý đã được issue-link claim.
                    wmsTaskService.getObject().dispatchPickingForGi(context, id, code);
                } else if (TransactionType.GI.getValue().equals(transaction)
                        && wmsGiExecutionPolicyService.getObject().requiresLocalPicking(context, headerDTO)) {
                    // GI trực tiếp có Picking riêng vẫn giữ nguyên lifecycle cũ.
                    wmsTaskService.getObject().dispatchPickingForGi(context, id, code);
                }

                if (TransactionType.GI.getValue().equals(transaction)) {
                    if (allocationService.getObject().isDoPickingGoodsIssue(context, headerDTO.getId())) {
                        allocationService.getObject().completeDoPickingGI(context, id);
                    } else if (ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                            .equals(headerDTO.getRequestSourceType())) {
                        allocationService.getObject().completeRequestGI(context, id);
                    }
                }
            }
            if (TransactionType.TRANSFER.getValue().equals(transaction)
                    && headerDTO.getData() != null
                    && InvHeader.WMS_TRANSFER_POSTED.equals(
                    headerDTO.getData().get(InvHeader.WMS_TRANSFER_EXECUTION_STATE_KEY))) {
                wmsTaskService.getObject().markTransferPosted(context, id);
            }
            // Chốt đầu phiếu cùng transaction với tồn và tổng tiền; lỗi phải rollback toàn bộ.
            prdInvRefService.recordApproved(context, headerDTO);
            if (!isCancelDocument) {
                headerWriter.post(context, headerDTO);
                // Tồn/nhả giữ và header đã chốt trên cùng connection. Ghi usage DO–GI cuối;
                // lỗi HTTP rollback kho, lỗi commit kho được bù usage trong afterCompletion.
                if (!doIssuePlan.usages().isEmpty()) {
                    doReferences.recordApprovedDoUsage(context, doIssuePlan);
                }
                doReferences.recordApprovedPickingDoUsage(context, headerDTO);
            }
        } catch (RuntimeException e) {
            hasError = true;
            logSyncData.setStatus(ApplicationConstants.STATUS_INACTIVE);
            logSyncData.setState(ApplicationConstants.LogSyncDataStatus.ERROR.name());
            logSyncData.setMessageError(LogSyncDataService.errorMessage(e));
            logSyncData.setStackTrace(ExceptionUtils.getStackTrace(e));
            log.error("---> InvHeaderService.post() ---> Error: {}", e.getMessage(), e);
            // Truyền lỗi về biên transaction để không commit dở dữ liệu kho.
            throw e;
        } finally {
            Instant end = Instant.now();

            logSyncData.setEndDate(end);
            logSyncData.setTimeSync(Duration.between(start, end).toMillis() / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(
                    ObjectUtils.isEmpty(context.getRequester())
                            ? "system"
                            : context.getRequester()
            );

            if (!hasError) {
                logSyncData.setState(ApplicationConstants.LogSyncDataStatus.SUCCESS.name());
            }
            // Log được lưu bằng transaction độc lập để không bị rollback theo
            // transaction cập nhật tồn/chứng từ khi quá trình đồng bộ thất bại.
            logSyncDataService.getObject().saveLog(logSyncData);
        }
    }

    /**
     * Tính và chốt dữ liệu cho bước POS/BOM không đồng bộ GL; luôn gỡ cờ ThreadLocal trong finally.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void calculateOnlyForPos(
            RequestContext context, InvHeaderDTO headerDTO, Integer prevStatus,
            Set<String> postableAccountCodes
    ) {
        String transaction = headerDTO.getTransaction();
        String refType = headerDTO.getRefType();
        String code = headerDTO.getCode();

        Instant start = Instant.now();
        String method = "InvHeaderService.processCalculationOnlyForPos() ---> Type: " + transaction;
        LogSyncData logSyncData =
                LogSyncData.of(context, code, method, transaction, ApplicationConstants.LogSyncDataStatus.INIT.name());
        boolean hasError = false;
        AbstractCalculationHandler.SKIP_GL_SYNC.set(true);
        try {
            supportService.checkIsOpenPeriod(context, ApplicationConstants.MODULE_ID.INV, headerDTO.getTransDate());

            validateApprovalPostingAccounts(
                    context, headerDTO, "InvHeaderService.processCalculationOnlyForPos",
                    postableAccountCodes);

            boolean isCancelDocument = ValidateUtils.isCancelDocument(transaction, refType);
            if (isCancelDocument) {
                DocumentHandler handler = documentHandlerFactory.getObject().get(transaction);
                CancellationExecutionContext.withoutGl(
                        () -> handler.approved(context, List.of(headerDTO)));
            } else {
                calculationHandlerFactory.getObject()
                        .calculateDetails(context, transaction, prevStatus, headerDTO, true);
            }
            // Chỉ ghi tham chiếu sau khi xử lý tồn thành công trong cùng transaction.
            prdInvRefService.recordApproved(context, headerDTO);
            if (!isCancelDocument) {
                headerWriter.post(context, headerDTO);
            }
            // flush() đẩy pending JPA SQL xuống DB connection (vẫn trong TX, chưa commit).
            // clear() xóa JPA L1 cache để bước BOM tiếp theo (B2→B3) đọc lại fresh từ DB,
            // tránh trường hợp raw JDBC trong saveBatchAll() cập nhật item_warehouse nhưng
            // JPA vẫn trả entity cũ từ cache → dẫn đến lỗi "not_enough" ở bước GI tiếp theo.
            entityManager.flush();
            entityManager.clear();
        } catch (Exception e) {
            hasError = true;
            logSyncData.setStatus(ApplicationConstants.STATUS_INACTIVE);
            logSyncData.setState(ApplicationConstants.LogSyncDataStatus.ERROR.name());
            logSyncData.setMessageError(LogSyncDataService.errorMessage(e));
            logSyncData.setStackTrace(ExceptionUtils.getStackTrace(e));
            log.error("---> InvHeaderService.processCalculationOnlyForPos() ---> Error: {}", e.getMessage(), e);
            throw e;
        } finally {
            AbstractCalculationHandler.SKIP_GL_SYNC.remove();
            Instant end = Instant.now();
            logSyncData.setEndDate(end);
            logSyncData.setTimeSync(Duration.between(start, end).toMillis() / 1000.0);
            logSyncData.setModifiedDate(end);
            logSyncData.setUpdateBy(ObjectUtils.isEmpty(context.getRequester()) ? "system" : context.getRequester());
            if (!hasError) {
                logSyncData.setState(ApplicationConstants.LogSyncDataStatus.SUCCESS.name());
            }
            logSyncDataService.getObject().saveLog(logSyncData);
        }
    }

    /**
     * Tính chi tiết Core/Picking một lần qua calculateDetails, không ghi header tại factory.
     * isThrow=true yêu cầu ném lỗi để rollback; cờ SKIP_GL_SYNC chỉ trì hoãn GL.
     * Caller gom đủ marker/ledger rồi mới chốt writer cuối.
     */
    public static void calculateApprovedDocumentOnce(
            CalculationHandlerFactory calculationHandlerFactory,
            RequestContext context,
            String transaction,
            Integer prevStatus,
            InvHeaderDTO headerDTO,
            boolean requestPickingGoodsIssue
    ) {
        String calculationType = requestPickingGoodsIssue
                ? PickingGICalculationHandler.TYPE
                : transaction;
        // Caller gom marker/ledger rồi mới ghi đầu phiếu, GL chạy sau commit.
        AbstractCalculationHandler.SKIP_GL_SYNC.set(true);
        try {
            calculationHandlerFactory.calculateDetails(
                    context, calculationType, prevStatus, headerDTO, true);
        } finally {
            AbstractCalculationHandler.SKIP_GL_SYNC.remove();
        }
    }
}
