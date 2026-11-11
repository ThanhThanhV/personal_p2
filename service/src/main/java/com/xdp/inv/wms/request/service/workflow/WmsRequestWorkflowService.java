package com.xdp.inv.wms.request.service.workflow;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.handler.workflow.WmsRequestWorkflowHandler;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.request.service.outbound.WmsAutomaticPickingService;
import com.xdp.inv.wms.validation.WmsDocumentCodeValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
public class WmsRequestWorkflowService {

    private final List<WmsRequestWorkflowHandler> handlers;
    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;
    private final WmsAutomaticPickingService automaticPickingService;
    private final MdInventoryCatalog mdCatalog;

    public WmsRequestHeader start(RequestContext context, Long id) {
        WmsRequestHeader snapshot = requireHeader(context, id);
        List<String> lockKeys = buildMutationLockKeys(context, id);
        return redisLockService.executeMultiLock(
                lockKeys,
                () -> transactionTemplate.execute(status -> startLocked(context, snapshot)),
                2,
                100L
        );
    }

    private WmsRequestHeader startLocked(RequestContext context, WmsRequestHeader header) {
        WmsDocumentCodeValidator.validateStored(header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_status,
                    header.getStatus());
        }
        WmsRequestWorkflowHandler handler = getHandler(header);
        mdCatalog.validateActiveItems(context, requestLineRepo.findByCompanyIdAndHeaderId(
                        context.getCompanyId(), header.getId()).stream()
                .map(WmsRequestLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet()));
        handler.onStartRequest(context, header);
        boolean workflowStarted = false;
        try {
            handler.startWorkflow(context, header);
            workflowStarted = true;
            header.setStatus(ApplicationConstants.STATUS_PENDING);
            header.setModifiedDate(Instant.now());
            return requestHeaderRepo.save(header);
        } catch (RuntimeException exception) {
            if (workflowStarted) {
                try {
                    handler.cancelWorkflow(context, header);
                } catch (RuntimeException cancelException) {
                    exception.addSuppressed(cancelException);
                }
            }
            try {
                handler.onReject(context, header);
            } catch (RuntimeException rollbackException) {
                exception.addSuppressed(rollbackException);
            }
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_workflow_start,
                    exception.getMessage());
        }
    }

    public WmsRequestHeader cancel(
            RequestContext context, Integer status, WorkflowRequest request) {
        Long id = request != null && request.getRootId() != null ? request.getRootId() : 0L;
        WmsRequestHeader before = requireHeader(context, id);
        Integer originalStatus = before.getStatus();
        WmsRequestHeader rejected = reject(context, id);
        if (!ApplicationConstants.STATUS_NEW.equals(originalStatus)) {
            getHandler(before).cancelWorkflow(context, before);
        }
        rejected.setStatus(status != null ? status : ApplicationConstants.STATUS_CANCELLED);
        rejected.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        rejected.setModifiedDate(Instant.now());
        return requestHeaderRepo.save(rejected);
    }

    public void finish(RequestContext context, Integer status, WorkflowRequest request) {
        Long id = request != null && request.getRootId() != null ? request.getRootId() : 0L;
        StaticContextAccessor.getBean(LogSyncDataService.class).logProcessVoid(
                context,
                String.valueOf(id),
                "WmsRequestWorkflowService.finish() ---> Status: " + status,
                "WMS_REQUEST",
                () -> finishLogged(context, status, id),
                true
        );
    }

    private void finishLogged(RequestContext context, Integer status, Long id) {
        WmsRequestHeader header = requireHeader(context, id);
        if (ApplicationConstants.STATUS_APPROVED.equals(status)
                && ApplicationConstants.STATUS_APPROVED.equals(header.getStatus())
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode().equals(header.getState())) {
            approve(context, id);
            return;
        }
        if (!ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_status,
                    header.getStatus());
        }
        if (ApplicationConstants.STATUS_APPROVED.equals(status)) {
            approve(context, id);
        } else if (ApplicationConstants.STATUS_REJECTED.equals(status)) {
            reject(context, id);
        } else {
            header.setStatus(status);
            header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
            header.setModifiedDate(Instant.now());
            requestHeaderRepo.save(header);
        }
    }

    private WmsRequestHeader requireHeader(RequestContext context, Long id) {
        return requestHeaderRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));
    }

    public WmsRequestHeader approve(RequestContext context, Long id) {
        String lockKey = RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id);
        WmsRequestHeader approved = redisLockService.execute(lockKey,
                () -> transactionTemplate.execute(status -> approveLocked(context, id)));
        // Run outside the approval transaction and request lock: Picking generation acquires its
        // own request/inventory locks. Propagate failures so callers never receive a false success.
        automaticPickingService.ensureAfterApproval(context, approved);
        return approved;
    }

    private WmsRequestHeader approveLocked(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        WmsDocumentCodeValidator.validateStored(header.getCode());

        mdCatalog.validateActiveItems(context, requestLineRepo.findByCompanyIdAndHeaderId(
                        context.getCompanyId(), header.getId()).stream()
                .map(WmsRequestLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet()));

        // Retrying approve is a supported recovery path when the request commit succeeded but
        // automatic Picking creation failed afterwards.
        if (Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(header.getState())) {
            return header;
        }

        WmsRequestWorkflowHandler handler = getHandler(header);
        handler.onApprove(context, header);

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return requestHeaderRepo.save(header);
    }

    public WmsRequestHeader reject(RequestContext context, Long id) {
        List<String> lockKeys = buildMutationLockKeys(context, id);
        return redisLockService.executeMultiLock(
                lockKeys,
                () -> transactionTemplate.execute(status -> rejectLocked(context, id)),
                2,
                100L
        );
    }

    private WmsRequestHeader rejectLocked(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        WmsRequestWorkflowHandler handler = getHandler(header);
        handler.onReject(context, header);

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return requestHeaderRepo.save(header);
    }

    public WmsRequestHeader close(RequestContext context, Long id) {
        List<String> lockKeys = buildMutationLockKeys(context, id);
        return redisLockService.executeMultiLock(
                lockKeys,
                () -> transactionTemplate.execute(status -> closeLocked(context, id)),
                2,
                100L
        );
    }

    private WmsRequestHeader closeLocked(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        WmsRequestWorkflowHandler handler = getHandler(header);
        handler.onClose(context, header);

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return requestHeaderRepo.save(header);
    }

    private WmsRequestWorkflowHandler getHandler(WmsRequestHeader header) {
        return handlers.stream()
                .filter(h -> h.supports(header))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_handler,
                        header.getCode(), header.getType()));
    }

    private List<String> buildMutationLockKeys(RequestContext context, Long id) {
        // Spring Data streaming queries must be opened and consumed while a transaction keeps
        // the underlying connection alive. This method is private, so @Transactional here would
        // not be applied through Spring's proxy; use the template explicitly instead.
        return Objects.requireNonNull(transactionTemplate.execute(
                status -> buildMutationLockKeysInTransaction(context, id)));
    }

    private List<String> buildMutationLockKeysInTransaction(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo
                .findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));
        List<String> lockKeys = new ArrayList<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id));

        boolean goodsIssue = ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(header.getType());
        boolean transfer = ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode()
                .equalsIgnoreCase(header.getType());
        if (!goodsIssue && !transfer) {
            return lockKeys;
        }

        try (Stream<WmsRequestLine> stream = requestLineRepo
                .streamAllByCompanyIdAndHeaderId(context.getCompanyId(), id)) {
            List<WmsRequestLine> lines = stream.toList();

            lines.stream()
                    .map(line -> RedisLockService.LockKeyBuilder.itemWarehouse(
                            context.getCompanyId(),
                            line.getItemId(),
                            line.getSiteId(),
                            line.getWarehouseId(),
                            line.getLocationId()
                    ))
                    .distinct()
                    .forEach(lockKeys::add);

            if (transfer) {
                lines.stream()
                        .map(WmsRequestLine::getId)
                        .map(lineId -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                                context.getCompanyId(),
                                ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode(),
                                lineId
                        ))
                        .forEach(lockKeys::add);

                lines.stream()
                        .map(WmsRequestLine::getLotId)
                        .filter(java.util.Objects::nonNull)
                        .map(lotId -> RedisLockService.LockKeyBuilder.lot(
                                context.getCompanyId(),
                                lotId
                        ))
                        .distinct()
                        .forEach(lockKeys::add);
            }
        }
        return lockKeys;
    }
}
