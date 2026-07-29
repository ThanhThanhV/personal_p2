package com.xdp.inv.wms.request.service.workflow;

import com.xdp.inv.wms.request.service.outbound.WmsAutomaticPickingService;

import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.handler.workflow.WmsRequestWorkflowHandler;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
public class WmsRequestTransitionService {

    private final List<WmsRequestWorkflowHandler> handlers;
    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;
    private final WmsAutomaticPickingService automaticPickingService;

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
        WmsRequestHeader header = requestHeaderRepo
                .findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));
        List<String> lockKeys = new ArrayList<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id));

        boolean goodsIssue = ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(header.getType());
        boolean transfer = ApplicationConstants.WmsRequestType.REQ_TRN.getCode()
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
                                ApplicationConstants.WmsRequestType.REQ_TRN.getCode(),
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
