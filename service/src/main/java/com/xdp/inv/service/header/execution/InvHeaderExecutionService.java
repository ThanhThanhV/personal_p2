package com.xdp.inv.service.header.execution;

import com.xdp.inv.handler.transaction.gi.material.GIMaterialTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.header.posting.InvHeaderPostingService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService.LockPlan;
import com.xdp.inv.service.workflow.support.RequestContextScope;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isGiMaterial;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.isWmsRequestTransfer;
import static com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowRules.markExecutionState;

/**
 * Quản lý hai giai đoạn release và ghi sổ sau thực thi cho GI/Transfer có WMS.
 * <p><b>Release từ workflow:</b> kiểm PENDING/marker để nhận biết lần gọi lặp, đặt APPROVED và
 * marker RELEASED rồi writer.update cuối trong transaction của caller. GI chờ Picking;
 * Transfer tự tạo task sau commit khi cấu hình AUTO_CREATE, giữ fallback hiện hành khi không có synchronization.</p>
 * <p><b>Callback WMS:</b> postReleasedGoodsIssueIfReady/postReleasedTransferIfReady kiểm marker và
 * tiến độ thực thi, lấy khóa nghiệp vụ rồi mở transaction. Dưới khóa đọc lại và kiểm điều kiện
 * lần nữa; chỉ khi đủ mới gắn POSTED trên DTO và gọi PostingService. Phiếu đã POSTED trả thành công
 * theo cơ chế hiện hữu mà không ghi sổ lại.</p>
 * <p>Release và post sau execution là hai command khác nhau, mỗi command sở hữu lần ghi cuối riêng.
 * Không hiểu APPROVED/RELEASED là đã ghi biến động tồn kho, không lưu marker POSTED trước calculation.</p>
 * <p>Lỗi tạo task được lưu metadata bằng transaction REQUIRES_NEW để theo dõi/phục hồi;
 * đó là command metadata độc lập, không phải lần lưu thứ hai của transaction phê duyệt thành công.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InvHeaderExecutionService {

    private final InvHeaderDocumentReader documents;
    private final InvHeaderPostingService postingService;
    private final InvHeaderWriter headerWriter;
    private final InvHeaderWorkflowLockService workflowLocks;
    private final TransactionTemplate transactionTemplate;
    private final ObjectProvider<WmsTaskService> wmsTaskService;
    private final ObjectProvider<WmsConfigService> wmsConfigService;
    private final ObjectProvider<GIMaterialTransactionHandler> giMaterialTransactionHandlerProvider;

    public boolean requiresTransferTask(
            RequestContext context,
            InvHeader header
    ) {
        if (!isWmsRequestTransfer(header)) {
            return false;
        }
        TenantWmsConfig config = wmsConfigService.getObject().getWmsConfig(
                context,
                header.getData(),
                header.getDocumentDate()
        );
        return config != null && config.isEnableWarehouseLogistics();
    }

    /**
     * Caller có transaction: ghi APPROVED/RELEASED một lần và đăng ký tạo task sau commit nếu AUTO_CREATE; replay bỏ qua ghi.
     */
    public void releaseTransferForExecution(
            RequestContext context,
            InvHeader header
    ) {
        if (header.isReleasedTransfer() || header.isPostedTransfer()) {
            return;
        }
        if (!ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }

        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_RELEASED);
        header.setUpdateBy(context.getRequester());
        header.setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now());
        InvHeader released = headerWriter.update(context, header);

        TenantWmsConfig config = wmsConfigService.getObject().getWmsConfig(
                context,
                released.getData(),
                released.getDocumentDate()
        );
        boolean autoCreate = config != null
                && ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode()
                .equals(config.getTransferCreationMode());
        if (!autoCreate) {
            return;
        }

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            createTransferTaskAfterRelease(
                                    context,
                                    released.getId()
                            );
                        }
                    }
            );
        } else {
            createTransferTaskAfterRelease(context, released.getId());
        }
    }

    private void createTransferTaskAfterRelease(
            RequestContext context,
            Long headerId
    ) {
        InvHeader released = documents.findById(context, headerId);
        try {
            wmsTaskService.getObject().generateTransferTask(
                    context,
                    released.getCode()
            );
            clearExecutionError(context, released, "wmsTransferCreationError");
        } catch (RuntimeException exception) {
            recordExecutionError(
                    context,
                    released,
                    "wmsTransferCreationError",
                    exception
            );
            log.error(
                    "Cannot auto-create Transfer task for released TRANSFER {}",
                    released.getCode(),
                    exception
            );
        }
    }

    /**
     * Đã POSTED thì trả true; chưa đủ execution trả false; khi đủ thì lấy khóa, đọc lại và post trong transaction.
     */
    public boolean postReleasedTransferIfReady(
            RequestContext context,
            Long id
    ) {
        InvHeader snapshot = documents.findById(context, id);
        if (snapshot.isPostedTransfer()) {
            return true;
        }
        if (!snapshot.isReleasedTransfer()
                || !wmsTaskService.getObject().isTransferCompletedForTrn(
                context,
                snapshot.getCode()
        )) {
            return false;
        }

        return postUnderWorkflowLocks(context, id, () -> postReleasedTransferLocked(context, id));
    }

    private boolean postReleasedTransferLocked(
            RequestContext context,
            Long id
    ) {
        InvHeader header = documents.findById(context, id);
        if (header.isPostedTransfer()) {
            return true;
        }
        if (!header.isReleasedTransfer()
                || !wmsTaskService.getObject().isTransferCompletedForTrn(
                context,
                header.getCode()
        )) {
            return false;
        }

        InvHeaderDTO headerDTO = documents.getById(context, id);
        if (isGiMaterial(header)) {
            giMaterialTransactionHandlerProvider.ifAvailable(handler -> handler.validatePersisted(context, header));
        }
        headerDTO.setStatus(ApplicationConstants.STATUS_APPROVED);
        markExecutionState(headerDTO, InvHeader.WMS_TRANSFER_EXECUTION_STATE_KEY, InvHeader.WMS_TRANSFER_POSTED);
        postingService.post(
                context,
                headerDTO,
                ApplicationConstants.STATUS_PENDING
        );

        return true;
    }

    private void clearExecutionError(RequestContext context, InvHeader header, String key) {
        if (header.getData() == null || !header.getData().containsKey(key)) {
            return;
        }
        writeExecutionError(context, header.getId(), key, null);
    }

    private void recordExecutionError(
            RequestContext context,
            InvHeader header,
            String key,
            RuntimeException exception
    ) {
        writeExecutionError(context, header.getId(), key, exception.getMessage());
    }

    /**
     * Lưu hoặc xóa lỗi tạo task bằng REQUIRES_NEW; reload version hiện tại trước patch metadata qua writer.
     */
    private void writeExecutionError(RequestContext context, Long id, String key, String error) {
        TransactionTemplate metadataTransaction = new TransactionTemplate(transactionTemplate.getTransactionManager());
        metadataTransaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        metadataTransaction.execute(status -> {
            InvHeader current = documents.findById(context, id);
            Map<String, Object> data =
                    current.getData() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(current.getData());
            if (error == null) {
                data.remove(key);
            } else {
                data.put(key, error);
            }
            current.setData(data);
            headerWriter.update(context, current);
            return null;
        });
    }

    /**
     * Ghi release GI trong transaction caller, chưa tính tồn; marker RELEASED/POSTED giúp callback lặp không ghi lại.
     */
    public void releaseGoodsIssueForPicking(RequestContext context, Long id) {
        InvHeader header = documents.findById(context, id);
        if (header.isReleasedGoodsIssue() || header.isPostedGoodsIssue()) {
            return;
        }
        if (!ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(ValidationCode.inv_header_not_pending);
        }

        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        header.markWmsGiExecutionState(InvHeader.WMS_GI_RELEASED);
        header.setUpdateBy(context.getRequester());
        header.setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime() : Instant.now());
        headerWriter.update(context, header);

    }

    /**
     * Lấy khóa nguồn/tồn rồi kiểm Picking lại trong transaction; chỉ gọi posting khi GI đã release và Picking hoàn thành.
     */
    public boolean postReleasedGoodsIssueIfReady(RequestContext context, Long id) {
        InvHeader snapshot = documents.findById(context, id);
        if (snapshot.isPostedGoodsIssue()) {
            return true;
        }
        if (!snapshot.isReleasedGoodsIssue()) {
            return false;
        }

        return postUnderWorkflowLocks(context, id, () -> postReleasedGoodsIssueLocked(context, id));
    }

    /**
     * Posting sau WMS dùng cùng khóa/guard với workflow, giữ audit qua cả chờ khóa và commit.
     */
    private boolean postUnderWorkflowLocks(RequestContext context, Long id, Supplier<Boolean> action) {
        try (RequestContextScope ignored = RequestContextScope.open(context)) {
            LockPlan plan = workflowLocks.plan(context, ApplicationConstants.STATUS_APPROVED, id);
            return workflowLocks.execute(plan, () -> transactionTemplate.execute(status -> {
                workflowLocks.validateLockedSnapshot(context, plan);
                return action.get();
            }));
        }
    }

    private boolean postReleasedGoodsIssueLocked(RequestContext context, Long id) {
        InvHeader header = documents.findById(context, id);
        if (header.isPostedGoodsIssue()) {
            return true;
        }
        if (!header.isReleasedGoodsIssue()
                || !wmsTaskService.getObject().isPickingCompletedForGi(context, header.getCode())) {
            return false;
        }

        InvHeaderDTO headerDTO = documents.getById(context, id);
        headerDTO.setStatus(ApplicationConstants.STATUS_APPROVED);
        markExecutionState(headerDTO, InvHeader.WMS_GI_EXECUTION_STATE_KEY, InvHeader.WMS_GI_POSTED);
        postingService.post(context, headerDTO, ApplicationConstants.STATUS_PENDING);
        return true;
    }
}
