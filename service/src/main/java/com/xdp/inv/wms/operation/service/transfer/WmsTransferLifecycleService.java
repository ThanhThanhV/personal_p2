package com.xdp.inv.wms.operation.service.transfer;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.model.WmsTransferExecution;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.operation.repository.WmsTransferExecutionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Quản lý trạng thái thực thi, hoàn tác và posting của Transfer task. */
@Service
@RequiredArgsConstructor
public class WmsTransferLifecycleService {

    private final InvHeaderRepo invHeaderRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final WmsTransferExecutionRepo transferExecutionRepo;
    private final WmsTaskRepo taskRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final TransferLocationMovementService transferLocationMovementService;
    private final WmsConfigService wmsConfigService;

    /** Kiểm tra toàn bộ SOURCE LotTransaction của TRN đã được Mobile thực hiện đủ. */
    @Transactional(readOnly = true)
    public boolean isTransferCompletedForTrn(
            RequestContext context,
            String trnCode
    ) {
        InvHeader header = invHeaderRepo.findByCompanyIdAndCode(
                        context.getCompanyId(),
                        trnCode
                )
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_validate_not_found_source,
                        ApplicationConstants.WmsTaskType.TRANSFER.getCode(),
                        trnCode
                ));
        List<LotTransaction> sources;
        try (Stream<LotTransaction> stream =
                     lotTransactionRepo.findByCompanyIdAndInvHeaderId(
                             context.getCompanyId(),
                             header.getId()
                     )) {
            sources = stream
                    .filter(transaction ->
                            ApplicationConstants.TransferType.SOURCE
                                    .getValue()
                                    .equals(transaction.getRefType()))
                    .toList();
        }
        if (sources.isEmpty()) {
            return false;
        }

        Map<Long, BigDecimal> executedBySource;
        try (Stream<WmsTransferExecution> stream =
                     transferExecutionRepo
                             .streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                                     context.getCompanyId(),
                                     header.getId(),
                                     Set.of(ApplicationConstants
                                             .WmsTransferExecutionState
                                             .COMPLETED.name())
                             )) {
            executedBySource = stream.collect(Collectors.groupingBy(
                    WmsTransferExecution::getSourceLotTransactionId,
                    Collectors.reducing(
                            BigDecimal.ZERO,
                            execution -> ObjectUtils.defaultIfNull(
                                    execution.getQuantity(),
                                    BigDecimal.ZERO
                            ),
                            BigDecimal::add
                    )
            ));
        }

        return sources.stream().allMatch(source ->
                executedBySource.getOrDefault(
                        source.getId(),
                        BigDecimal.ZERO
                ).subtract(ObjectUtils.defaultIfNull(
                        source.getQuantity(),
                        BigDecimal.ZERO
                )).abs().compareTo(ApplicationConstants.EPSILON) <= 0
        );
    }


    /**
     * Gom khóa cần thiết trước khi hủy TRN đã release.
     *
     * <p>Chỉ đọc theo batch; caller thêm các khóa này vào cùng multi-lock của
     * chứng từ để cancel và put-back chạy nguyên tử.</p>
     */
    @Transactional(readOnly = true)
    public List<String> buildTransferCancellationLockKeys(
            RequestContext context,
            String trnCode
    ) {
        List<WmsTaskLine> lines = taskLineRepo
                .findByCompanyIdAndRefHeaderCode(
                        context.getCompanyId(),
                        trnCode
                );
        Set<String> lockKeys = new LinkedHashSet<>();

        lines.stream()
                .map(WmsTaskLine::getTaskId)
                .filter(Objects::nonNull)
                .map(taskId -> RedisLockService.LockKeyBuilder.wmsTask(
                        context.getCompanyId(),
                        taskId
                ))
                .forEach(lockKeys::add);

        for (WmsTaskLine line : lines) {
            addItemLocationLockKey(
                    lockKeys,
                    context.getCompanyId(),
                    line,
                    line.getFromLocationId(),
                    line.getLotId()
            );
            addItemLocationLockKey(
                    lockKeys,
                    context.getCompanyId(),
                    line.getToSiteId(),
                    line.getToWarehouseId(),
                    line.getToLocationId(),
                    line.getItemId(),
                    line.getToLotId()
            );
        }
        return new ArrayList<>(lockKeys);
    }


    /**
     * Hoàn tác movement và đóng task khi TRN RELEASED bị hủy trước posting.
     */
    @Transactional
    public void cancelTransferForTrn(
            RequestContext context,
            Long invHeaderId,
            String trnCode
    ) {
        InvHeader header = invHeaderRepo.findByCompanyIdAndId(
                        context.getCompanyId(),
                        invHeaderId
                )
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.TRN.getCode(),
                        trnCode
                ));
        if (header.isPostedTransfer()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_validate_invalid_source_status,
                    trnCode,
                    header.getWmsTransferExecutionState()
            );
        }

        List<WmsTransferExecution> executions;
        try (Stream<WmsTransferExecution> stream = transferExecutionRepo
                .streamAllByCompanyIdAndInvHeaderId(
                        context.getCompanyId(),
                        invHeaderId
                )) {
            executions = stream.toList();
        }
        if (executions.stream().anyMatch(WmsTransferExecution::isPosted)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_validate_invalid_source_status,
                    trnCode,
                    ApplicationConstants.WmsTransferExecutionState.POSTED.name()
            );
        }

        List<WmsTransferExecution> completed = executions.stream()
                .filter(WmsTransferExecution::isCompleted)
                .toList();
        if (!completed.isEmpty()) {
            WmsTask movementReference = WmsTask.builder()
                    .id(0L)
                    .companyId(context.getCompanyId())
                    .code(trnCode)
                    .taskType(ApplicationConstants.WmsTaskType.TRANSFER.getCode())
                    .build();
            transferLocationMovementService.putBack(
                    context,
                    movementReference,
                    completed
            );
            completed.forEach(execution -> execution.markCancelled(context));
            transferExecutionRepo.saveAll(completed);
        }

        List<WmsTaskLine> lines = taskLineRepo
                .findByCompanyIdAndRefHeaderCode(
                        context.getCompanyId(),
                        trnCode
                );
        Set<Long> taskIds = lines.stream()
                .map(WmsTaskLine::getTaskId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<WmsTask> tasks = taskIds.isEmpty()
                ? List.of()
                : taskRepo.findAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        taskIds
                );
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        lines.forEach(line -> {
            line.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
            line.setStatus(ApplicationConstants.STATUS_CANCELLED);
            line.setUpdateBy(requester);
            line.setModifiedDate(now);
        });
        tasks.forEach(task -> {
            task.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
            task.setStatus(ApplicationConstants.STATUS_CANCELLED);
            task.setUpdateBy(requester);
            task.setModifiedDate(now);
        });
        taskLineRepo.saveAll(lines);
        taskRepo.saveAll(tasks);
    }


    /** Đồng bộ ledger sang POSTED trong cùng transaction ghi sổ TRN. */
    @Transactional
    public void markTransferPosted(
            RequestContext context,
            Long invHeaderId
    ) {
        List<WmsTransferExecution> executions;
        try (Stream<WmsTransferExecution> stream = transferExecutionRepo
                .streamAllByCompanyIdAndInvHeaderId(
                        context.getCompanyId(),
                        invHeaderId
                )) {
            executions = stream.toList();
        }
        if (executions.stream().anyMatch(execution ->
                ApplicationConstants.WmsTransferExecutionState.CANCELLED.name()
                        .equals(execution.getState()))) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_validate_invalid_state,
                    ApplicationConstants.WmsTransferExecutionState.CANCELLED.name()
            );
        }

        List<WmsTransferExecution> updates = executions.stream()
                .filter(WmsTransferExecution::isCompleted)
                .toList();
        updates.forEach(execution -> execution.markPosted(context));
        if (!updates.isEmpty()) {
            transferExecutionRepo.saveAll(updates);
        }
    }


    /**
     * Retry an toàn khi task đã đủ nhưng callback posting trước đó bị lỗi.
     */
    public boolean reconcileTransfer(
            RequestContext context,
            String trnCode
    ) {
        validateWmsLogisticsEnabled(context);
        InvHeader header = invHeaderRepo.findByCompanyIdAndCode(
                        context.getCompanyId(),
                        trnCode
                )
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.TRN.getCode(),
                        trnCode
                ));

        if (header.isPostedTransfer()) {
            markTransferPosted(context, header.getId());
            return true;
        }
        if (!header.isReleasedTransfer()) {
            return false;
        }

        InvHeaderService invHeaderService =
                StaticContextAccessor.getBean(InvHeaderService.class);
        return invHeaderService.postReleasedTransferIfReady(
                context,
                header.getId()
        );
    }


    private void addItemLocationLockKey(Set<String> lockKeys, Long companyId,
                                        WmsTaskLine line, Long locationId, Long lotId) {
        addItemLocationLockKey(lockKeys, companyId, line.getSiteId(), line.getWarehouseId(),
                locationId, line.getItemId(), lotId);
    }

    private void addItemLocationLockKey(Set<String> lockKeys, Long companyId,
                                        Long siteId, Long warehouseId, Long locationId,
                                        Long itemId, Long lotId) {
        if (locationId == null || itemId == null) return;
        lockKeys.add(RedisLockService.LockKeyBuilder.itemLocation(
                companyId, siteId != null ? siteId : 0L,
                warehouseId != null ? warehouseId : 0L, locationId, itemId, lotId));
    }

    private void validateWmsLogisticsEnabled(RequestContext context) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config == null || !config.isEnableWarehouseLogistics()) {
            throw new BusinessException(ApplicationConstants.ValidationCode
                    .wms_config_validate_not_equals_enable_warehouse_logistics);
        }
    }
}
