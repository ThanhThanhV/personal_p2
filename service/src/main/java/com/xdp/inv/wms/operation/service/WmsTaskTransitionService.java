package com.xdp.inv.wms.operation.service;

import com.xdp.inv.wms.operation.handler.workflow.WmsTaskWorkflowHandler;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class WmsTaskTransitionService {

    private final List<WmsTaskWorkflowHandler> handlers;
    private final WmsTaskRepo taskRepo;

    @Transactional
    public WmsTask approve(RequestContext context, Long id) {
        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        WmsTaskWorkflowHandler handler = getHandler(task);
        handler.onApprove(context, task);

        task.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        task.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return taskRepo.save(task);
    }

    @Transactional
    public WmsTask reject(RequestContext context, Long id) {
        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        WmsTaskWorkflowHandler handler = getHandler(task);
        handler.onReject(context, task);

        task.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        task.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return taskRepo.save(task);
    }

    @Transactional
    public WmsTask close(RequestContext context, Long id) {
        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        WmsTaskWorkflowHandler handler = getHandler(task);
        handler.onClose(context, task);

        task.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        task.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return taskRepo.save(task);
    }

    @Transactional
    public WmsTask startTask(RequestContext context, Long id) {
        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        WmsTaskWorkflowHandler handler = getHandler(task);
        handler.onStartTask(context, task);

        task.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        task.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return taskRepo.save(task);
    }

    private WmsTaskWorkflowHandler getHandler(WmsTask task) {
        return handlers.stream()
                .filter(h -> h.supports(task))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_handler,
                        task.getCode(), task.getTaskType()));
    }
}
