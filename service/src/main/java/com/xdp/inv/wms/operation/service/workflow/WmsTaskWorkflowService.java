package com.xdp.inv.wms.operation.service.workflow;

import com.xdp.inv.wms.operation.handler.workflow.WmsTaskWorkflowHandler;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.validation.WmsDocumentCodeValidator;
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
public class WmsTaskWorkflowService {

    private final List<WmsTaskWorkflowHandler> handlers;
    private final WmsTaskRepo taskRepo;

    @Transactional
    public WmsTask approve(RequestContext context, Long id) {
        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        WmsDocumentCodeValidator.validateStored(task.getCode());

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
        boolean workflowPending = ApplicationConstants.STATUS_PENDING.equals(task.getStatus());
        handler.onClose(context, task);
        if (workflowPending) {
            handler.cancelWorkflow(context, task);
        }

        task.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        task.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        return taskRepo.save(task);
    }

    @Transactional
    public WmsTask startTask(RequestContext context, Long id) {
        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        WmsDocumentCodeValidator.validateStored(task.getCode());

        if (!ApplicationConstants.STATUS_NEW.equals(task.getStatus())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_status,
                    task.getStatus());
        }
        if (!ApplicationConstants.WmsTaskState.NEW.getCode().equals(task.getState())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_state,
                    task.getState());
        }

        WmsTaskWorkflowHandler handler = getHandler(task);
        boolean workflowStarted = false;
        try {
            // Khởi tạo workflow trước khi chuyển task sang trạng thái đang thực hiện.
            handler.startWorkflow(context, task);
            workflowStarted = true;
            handler.onStartTask(context, task);

            task.setStatus(ApplicationConstants.STATUS_PENDING);
            task.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
            task.setModifiedDate(context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
            return taskRepo.save(task);
        } catch (RuntimeException startException) {
            // Workflow là hệ thống ngoài transaction DB, cần chủ động hủy nếu bước sau bị lỗi.
            if (workflowStarted) {
                try {
                    handler.cancelWorkflow(context, task);
                } catch (RuntimeException cancelException) {
                    startException.addSuppressed(cancelException);
                    log.error("Cannot compensate workflow for WMS task {}", task.getCode(), cancelException);
                }
            }
            throw startException;
        }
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
