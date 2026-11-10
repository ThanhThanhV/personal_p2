package com.xdp.inv.wms.operation.service.command;

import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.operation.service.query.WmsTaskQueryService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class WmsTaskCommandService {

    private final WmsTaskRepo taskRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final WmsConfigService wmsConfigService;
    private final WmsTaskQueryService taskQueryService;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;

    public WmsTaskDTO assign(RequestContext context, Long id, String operatorId) {
        String lockKey = RedisLockService.LockKeyBuilder.wmsTask(context.getCompanyId(), id);
        return redisLockService.execute(lockKey,
                () -> transactionTemplate.execute(status -> assignLocked(context, id, operatorId)));
    }

    private WmsTaskDTO assignLocked(RequestContext context, Long id, String operatorId) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        boolean isLogisticsEnabled = config != null && config.isEnableWarehouseLogistics();
        boolean isPicking = ApplicationConstants.WmsTaskType.PICKING.getCode().equalsIgnoreCase(task.getTaskType());
        if (isPicking ? isLogisticsEnabled : !isLogisticsEnabled) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_config_validate_not_equals_enable_warehouse_logistics);
        }
        boolean assignable = ApplicationConstants.WmsTaskState.NEW.getCode().equals(task.getState())
                || ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode().equals(task.getState());
        if (!assignable) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_state, task.getState());
        }
        task.setOperatorId(operatorId);
        task.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        task.setModifiedDate(Instant.now());
        WmsTask saved = taskRepo.save(task);
        List<WmsTaskLine> lines = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(), saved.getId());
        return taskQueryService.mapToDTO(context, saved, lines);
    }
}
