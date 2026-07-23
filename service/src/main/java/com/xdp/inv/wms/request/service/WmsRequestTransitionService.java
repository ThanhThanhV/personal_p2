package com.xdp.inv.wms.request.service;

import com.xdp.inv.wms.request.handler.workflow.WmsRequestWorkflowHandler;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

import com.xdp.inv.service.RedisLockService;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Slf4j
@RequiredArgsConstructor
public class WmsRequestTransitionService {

    private final List<WmsRequestWorkflowHandler> handlers;
    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;

    public WmsRequestHeader approve(RequestContext context, Long id) {
        String lockKey = RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id);
        return redisLockService.execute(lockKey,
                () -> transactionTemplate.execute(status -> approveLocked(context, id)));
    }

    private WmsRequestHeader approveLocked(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        WmsRequestWorkflowHandler handler = getHandler(header);
        handler.onApprove(context, header);

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return requestHeaderRepo.save(header);
    }

    public WmsRequestHeader reject(RequestContext context, Long id) {
        String lockKey = RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id);
        return redisLockService.execute(lockKey,
                () -> transactionTemplate.execute(status -> rejectLocked(context, id)));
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
        String lockKey = RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id);
        return redisLockService.execute(lockKey,
                () -> transactionTemplate.execute(status -> closeLocked(context, id)));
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
}
