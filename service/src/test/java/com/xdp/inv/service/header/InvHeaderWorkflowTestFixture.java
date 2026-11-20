package com.xdp.inv.service.header;

import com.xdp.inv.service.StockLimitService;
import com.xdp.inv.integration.MdInventoryCatalog;

import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;

import com.xdp.inv.handler.cancel_document.DocumentHandlerFactory;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.handler.transaction.adjust.AdjustAuditTransactionBusiness;
import com.xdp.inv.handler.transaction.gi.material.GIMaterialTransactionHandler;
import com.xdp.inv.handler.transaction.gr.material.GRMaterialTransactionHandler;
import com.xdp.inv.handler.transaction.gr.product.GRProdTransactionHandler;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.repository.*;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.*;
import com.xdp.inv.service.header.execution.InvHeaderExecutionService;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.ReceiptExpiryService;
import com.xdp.inv.service.header.posting.InvHeaderPostingService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.service.workflow.inv_header.*;
import com.xdp.inv.service.workflow.inv_header.InvHeaderCancellationService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderCompletionValidator;
import com.xdp.inv.service.workflow.inv_header.InvHeaderSubmissionService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderSubmissionValidator;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowResources;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowHandler;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowSnapshotService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderApprovalService;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.operation.service.outbound.PickingLocationMovementService;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.service.inbound.WmsInboundRequestExecutionService;
import com.xdp.inv.wms.request.service.transfer.WmsTransferRequestExecutionService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.workflow.sdk.service.WorkflowService;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Field;
import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Ghép các component thật sau khi tách service, tái sử dụng mock hạ tầng của regression cũ.
 * Test gọi public use case thay vì giữ private wrapper trong production để phục vụ reflection.
 */
public record InvHeaderWorkflowTestFixture(
        InvHeaderWorkflowLockService locks,
        InvHeaderPostingService posting,
        InvHeaderExecutionService execution,
        InvHeaderWorkflowHandler workflow,
        InvHeaderSubmissionValidator submissionValidator
) {
    public static InvHeaderWorkflowTestFixture wire(InvHeaderService facade, Object owner) {
        TransactionTemplate transactions = dependency(owner, "transactionTemplate", TransactionTemplate.class);
        lenient().when(transactions.execute(any())).thenAnswer(call -> {
            TransactionCallback<?> callback = call.getArgument(0);
            return callback == null ? null : callback.doInTransaction(null);
        });
        RedisLockService redis = dependency(owner, "redisLockService", RedisLockService.class);
        lenient().when(redis.executeMultiLock(anyList(), any(), anyInt(), anyLong()))
                .thenAnswer(call -> {
                    Supplier<?> action = call.getArgument(1);
                    return action == null ? null : action.get();
                });
        InvHeaderWriter writer = dependency(owner, "headerWriter", InvHeaderWriter.class);
        InvTransactionRepo rows = dependency(owner, "invTransactionRepo", InvTransactionRepo.class);
        InvHeaderDocumentReader documents = new InvHeaderDocumentReader(
                dependency(owner, "repo", InvHeaderRepo.class), writer, rows,
                dependency(owner, "lotTransactionRepo", LotTransactionRepo.class),
                dependency(owner, "wmsTaskLineRepo", WmsTaskLineRepo.class), transactions,
                dependency(owner, "entityManager", EntityManager.class));
        InvHeaderWorkflowResources resources = new InvHeaderWorkflowResources(
                dependency(owner, "serialFacade", SerialFacade.class), rows,
                beans(WmsTaskService.class), beans(WmsGiExecutionPolicyService.class),
                beans(ItemWarehouseAllocationService.class));
        InvHeaderPostingService posting = new InvHeaderPostingService(
                dependency(owner, "supportService", SupportService.class),
                dependency(owner, "accountUsageValidator", AccountUsageValidator.class),
                dependency(owner, "prdInvRefService", PrdInvRefService.class), writer,
                dependency(owner, "entityManager", EntityManager.class),
                beans(InvAccountingService.class), beans(CalculationHandlerFactory.class),
                beans(DocumentHandlerFactory.class), beans(WmsGiExecutionPolicyService.class),
                beans(WmsTaskService.class), beans(ItemWarehouseAllocationService.class),
                beans(LogSyncDataService.class), beans(IntegrationService.class), mock(GiDoReferenceService.class));
        AdjustAuditTransactionBusiness audit =
                dependency(owner, "adjustAuditTransactionBusiness", AdjustAuditTransactionBusiness.class);
        InvHeaderWorkflowLockService locks =
                new InvHeaderWorkflowLockService(documents, redis, audit, beans(WmsGiExecutionPolicyService.class),
                        beans(WmsTaskService.class), dependency(owner, "configService", ConfigService.class),
                        dependency(owner, "pickingLocationMovementService", PickingLocationMovementService.class));
        InvHeaderExecutionService execution =
                new InvHeaderExecutionService(documents, posting, writer, locks, transactions,
                        beans(WmsTaskService.class), beans(WmsConfigService.class),
                        beans(GIMaterialTransactionHandler.class));
        InvHeaderCompletionValidator validator = new InvHeaderCompletionValidator(documents,
                dependency(owner, "grPoRefs", GrPoRefService.class), audit,
                productionHandler(owner, "giMaterialTransactionHandlerProvider", GIMaterialTransactionHandler.class),
                productionHandler(owner, "grMaterialTransactionHandlerProvider", GRMaterialTransactionHandler.class),
                productionHandler(owner, "grProdTransactionHandlerProvider", GRProdTransactionHandler.class),
                mock(InvHeaderSubmissionValidator.class), mock(InventoryDocumentValidator.class));
        InvHeaderApprovalService approval = new InvHeaderApprovalService(documents, execution, posting,
                resources, dependency(owner, "grPoRefs", GrPoRefService.class), writer,
                beans(WmsGiExecutionPolicyService.class), mock(HistoricalStockValidator.class), mock(StockLimitService.class));
        InvHeaderSubmissionValidator submissionValidator = new InvHeaderSubmissionValidator(
                dependency(owner, "lotTransactionRepo", LotTransactionRepo.class), rows,
                dependency(owner, "itemWarehouseAllocationRepo", ItemWarehouseAllocationRepo.class),
                dependency(owner, "inboundRequestExecutionService",
                        WmsInboundRequestExecutionService.class),
                documents, beans(LotMasterRepo.class), beans(MdItemExchangeService.class),
                beans(InvTransactionService.class),
                beans(InvAccountingRepo.class), beans(MdInventoryCatalog.class), beans(DocumentHandlerFactory.class),
                beans(SiteService.class));
        InvHeaderWorkflowSnapshotService snapshots =
                new InvHeaderWorkflowSnapshotService(dependency(owner, "repo", InvHeaderRepo.class),
                        dependency(owner, "wmsRequestHeaderRepo",
                                WmsRequestHeaderRepo.class),
                        beans(WmsConfigService.class));
        InvHeaderSubmissionService submission =
                new InvHeaderSubmissionService(documents, submissionValidator, snapshots, resources, writer, rows,
                        audit, dependency(owner, "supportService", SupportService.class),
                        dependency(owner, "serialFacade", SerialFacade.class),
                        dependency(owner, "transferRequestExecutionService",
                                WmsTransferRequestExecutionService.class),
                        dependency(owner, "grPoRefs", GrPoRefService.class),
                        dependency(owner, "receiptExpiryService", ReceiptExpiryService.class),
                        dependency(owner, "workflowService", WorkflowService.class),
                        beans(ItemWarehouseAllocationService.class), beans(WmsGiExecutionPolicyService.class),
                        productionHandler(owner, "giMaterialTransactionHandlerProvider",
                                GIMaterialTransactionHandler.class),
                        productionHandler(owner, "grMaterialTransactionHandlerProvider",
                                GRMaterialTransactionHandler.class),
                        productionHandler(owner, "grProdTransactionHandlerProvider", GRProdTransactionHandler.class),
                        mock(HistoricalStockValidator.class), mock(InventoryDocumentValidator.class), mock(StockLimitService.class));
        InvHeaderCancellationService cancellation = new InvHeaderCancellationService(documents, writer, audit,
                dependency(owner, "grPoRefs", GrPoRefService.class),
                dependency(owner, "transferRequestExecutionService",
                        WmsTransferRequestExecutionService.class),
                dependency(owner, "workflowService", WorkflowService.class), resources,
                beans(WmsTaskService.class));
        InvHeaderWorkflowHandler workflow =
                new InvHeaderWorkflowHandler(locks, transactions, submission, cancellation, validator, approval);
        ReflectionTestUtils.setField(facade, "headerWorkflowHandler", workflow);
        ReflectionTestUtils.setField(facade, "executionService", execution);
        ReflectionTestUtils.setField(facade, "postingService", posting);
        ReflectionTestUtils.setField(facade, "workflowResources", resources);
        return new InvHeaderWorkflowTestFixture(locks, posting, execution, workflow, submissionValidator);
    }

    public void finish(RequestContext context, Integer status, Long id) {
        workflow.finish(context, status, WorkflowRequest.builder().rootId(id).build());
    }

    private static <T> T dependency(Object owner, String field, Class<T> type) {
        for (Field candidate : owner.getClass().getDeclaredFields()) {
            if (type.equals(candidate.getType())) {
                Object value = ReflectionTestUtils.getField(owner, candidate.getName());
                if (value != null) {
                    return type.cast(value);
                }
            }
        }
        return mock(type);
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> productionHandler(Object owner, String field, Class<T> type) {
        ObjectProvider<T> provider = ReflectionUtils.findField(owner.getClass(), field) == null
                ? null : (ObjectProvider<T>) ReflectionTestUtils.getField(owner, field);
        return provider == null ? beans(type) : provider;
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> beans(Class<T> type) {
        // Chỉ adapter test dùng locator cũ; các component production đều constructor-inject provider.
        return mock(ObjectProvider.class, call -> call.getMethod().getName().equals("getObject")
                ? StaticContextAccessor.getBean(type) : RETURNS_DEFAULTS.answer(call));
    }
}
