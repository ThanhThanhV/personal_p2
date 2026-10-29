package com.xdp.inv.service.workflow.inv_audit;

import com.xdp.inv.model.InvAudit;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.workflow.WorkflowHandler;
import com.xdp.inv.service.workflow.support.RequestContextScope;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.workflow.sdk.service.WorkflowService;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Điều phối gửi duyệt, hủy, hoàn tất và callback cập nhật cờ của phiếu kiểm kê InvAudit.
 * <p><b>Start/cancel/updateAudit:</b> public method mở transaction qua Spring trước khi lấy khóa
 * audit theo company/id. Khóa gắn với transaction và chỉ nhả khi transaction kết thúc.
 * Start kiểm NEW/RE_OPEN và nguồn; cancel chỉ cho NEW/PENDING để bảo vệ snapshot đã duyệt.</p>
 * <p><b>Finish:</b> log bao bên ngoài TransactionTemplate. Trong transaction: kiểm callback/PENDING,
 * khóa và đọc lại nguồn, validate khi APPROVED, cập nhật trạng thái detail theo auditId bằng batch
 * rồi saveAndFlush đầu phiếu. Log kết quả chỉ hoàn tất sau transaction nên bắt được cả lỗi commit.</p>
 * <p>Finish dùng chung RequestContextScope với Header, giữ company/người thao tác/thời gian đến hết
 * flush/commit và ghi log; khôi phục context caller khi kết thúc. Scope audit không chọn datasource tenant.</p>
 * <p>Kiểm kê duyệt tạo snapshot nguồn cho ADJ, không trực tiếp ghi tồn hay tự sinh phiếu điều chỉnh.
 * Persistence Audit vẫn là JPA hiện hữu; không dùng InvHeaderWriter hoặc ép cùng cách khóa của Header.</p>
 * <p>Triển khai WorkflowHandler cùng Header. Hợp đồng không quản lý transaction; các annotation
 * nằm tại public method dưới đây và phải được gọi qua bean Spring, kể cả callback riêng updateAudit.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InvAuditWorkflowHandler implements WorkflowHandler<InvAudit> {

    private final InvAuditRepo invAuditRepo;
    private final InvAuditDetailRepo invAuditDetailRepo;
    private final WorkflowService workflowService;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;
    private final LogSyncDataService logSyncDataService;
    private final InvAuditScopeValidator scopeValidator;

    /**
     * Transaction phải được Spring mở trước acquireTransactionLock; kiểm nguồn rồi gửi workflow và chốt PENDING.
     */
    @Override
    @Transactional
    public InvAudit start(RequestContext context, Long id) {
        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), id));
        InvAudit entity = invAuditRepo
                .findByIdAndCompanyId(id, context.getCompanyId())
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, id));

        Set<Integer> statusAllows = Set.of(
                ApplicationConstants.STATUS_NEW,
                ApplicationConstants.STATUS_RE_OPEN
        );
        if (!statusAllows.contains(entity.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }

        scopeValidator.validateStoredScope(context, entity);
        String entityName = StringUtils.toEntityName(InvAudit.class);

        Map<String, Object> variables = MapUtils.processMapperData(JsonObject.mapFrom(entity).getMap());
        workflowService.startRequest(context, entity.getId(), entityName,
                ApplicationConstants.WorkflowRootType.AUDIT.name(), entity.getName(), variables);

        entity.setStatus(ApplicationConstants.STATUS_PENDING);
        invAuditRepo.save(entity);

        return entity;
    }

    /**
     * Chỉ thu hồi NEW/PENDING; phiếu nháp không gọi hủy workflow ngoài và vẫn dùng cùng điểm save cuối.
     */
    @Override
    @Transactional
    public InvAudit cancel(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        Integer processStatus = Optional.ofNullable(status).orElse(ApplicationConstants.STATUS_CANCELLED);

        // Xác thực trạng thái yêu cầu trước khi thay đổi snapshot kiểm kê.
        ValidateUtils.validateStatusCancel(processStatus);

        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), rootId));

        InvAudit entity = invAuditRepo
                .findByIdAndCompanyId(rootId, context.getCompanyId())
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, rootId));

        // Kiểm kê đã duyệt là nguồn của ADJ; không hủy làm mất liên kết hoặc hạn mức điều chỉnh.
        if (!Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING)
                .contains(entity.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }

        if (!Objects.equals(entity.getStatus(), ApplicationConstants.STATUS_NEW)) {
            String entityName = StringUtils.toEntityName(InvAudit.class);
            workflowService.cancelRequest(context, entity.getId(), entityName,
                    ApplicationConstants.WorkflowRootType.AUDIT.name());
        }

        // Dùng chung điểm chốt cuối cho cả phiếu nháp và phiếu đã gửi duyệt.
        entity.setStatus(processStatus);
        invAuditRepo.save(entity);

        return entity;
    }

    /**
     * Đặt log bao ngoài transaction nghiệp vụ để lỗi flush/commit cũng được ghi nhận; không thêm transaction bao method này.
     */
    @Override
    public void finish(RequestContext context, Integer status, WorkflowRequest request) {
        // Scope bao ngoài cả transaction và log: callback JPA không đọc nhầm context của caller/thread tái dùng.
        try (RequestContextScope ignored = RequestContextScope.open(context)) {
            String code =
                    request == null || request.getRootId() == null ?
                            ApplicationConstants.WorkflowRootType.AUDIT.name() :
                            request.getRootId().toString();
            // Log phải bao cả lỗi flush/commit: kết thúc transaction nghiệp vụ rồi mới ghi log REQUIRES_NEW.
            logSyncDataService.logProcessVoid(context, code,
                    "InvAuditService.finishRequest() ---> Status: " + status,
                    ApplicationConstants.WorkflowRootType.AUDIT.name(),
                    () -> transactionTemplate.executeWithoutResult(
                            transaction -> finishRequestInTransaction(context, status, request)), true);
        }
    }

    /**
     * Đã có transaction từ finish: khóa nguồn, kiểm PENDING, cập nhật detail theo auditId rồi flush đầu phiếu.
     */
    private void finishRequestInTransaction(RequestContext context, Integer status, WorkflowRequest request) {
        if (request == null || request.getRootId() == null || request.getRootId() <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        if (status == null || !Set.of(ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.STATUS_REJECTED, ApplicationConstants.STATUS_CANCELLED).contains(status)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_workflow_status, status);
        }
        String state = Optional.ofNullable(request.getState()).orElse(StringUtils.EMPTY);
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);

        if (Objects.equals(rootId, 0L)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }

        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), rootId));

        InvAudit rootEntity = invAuditRepo
                .findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, rootId));

        if (!Objects.equals(rootEntity.getStatus(), ApplicationConstants.STATUS_PENDING)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }

        if (ApplicationConstants.STATUS_APPROVED.equals(status)) {
            scopeValidator.validateStoredScope(context, rootEntity);
        }
        rootEntity.setStatus(status);
        if (!ObjectUtils.isEmpty(state)) {
            rootEntity.setState(state);
        }

        // rootId là ID đầu phiếu: cập nhật chi tiết bằng auditId theo batch rồi chốt đầu phiếu.
        // Không tra detail.id = rootId vì đó là hai định danh độc lập.
        invAuditDetailRepo.updateWorkflowStatus(context.getCompanyId(), rootId, status,
                context.getRequestTime(), context.getRequester());

        invAuditRepo.saveAndFlush(rootEntity);
    }

    /**
     * Cập nhật cờ kết quả kiểm kê dưới khóa audit trong transaction; đây là callback riêng, không ghi tồn kho.
     */
    @Transactional
    public void updateAudit(RequestContext context, boolean updateAudit, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);

        if (Objects.equals(rootId, 0L)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }

        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), rootId));
        InvAudit rootEntity = invAuditRepo
                .findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, rootId));

        rootEntity.setUpdateAudit(updateAudit);
        invAuditRepo.save(rootEntity);
    }
}
