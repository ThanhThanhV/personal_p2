package com.xdp.inv.service;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AllocationCommandService {

    private static final int RETRY = 2;   // seconds
    private static final long WAIT_TIME = 200; // seconds

    RedisLockService redisLockService;
    ItemWarehouseAllocationService itemWarehouseAllocationService;

    public void processSO(
            RequestContext context,
            String policy,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) {
            return;
        }

        List<String> lockKeys = buildWarehouseLockKeys(context, DTOs);

        try {
            redisLockService.executeMultiLock(lockKeys, () -> {
                itemWarehouseAllocationService.processSO(context, policy, DTOs);
                return null;
            }, RETRY, WAIT_TIME);
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    public void processCancelSO(
            RequestContext context,
            String policy,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) {
            return;
        }

        List<String> lockKeys = buildWarehouseLockKeys(context, DTOs);

        try {
            redisLockService.executeMultiLock(lockKeys, () -> {
                itemWarehouseAllocationService.processCancelSO(context, policy, DTOs);
                return null;
            }, RETRY, WAIT_TIME);
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    public void processDO(
            RequestContext context,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) {
            return;
        }

        List<String> lockKeys = buildWarehouseLockKeys(context, DTOs);

        try {
            redisLockService.executeMultiLock(lockKeys, () -> {
                itemWarehouseAllocationService.processDO(context, DTOs);
                return null;
            }, RETRY, WAIT_TIME);
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    public void processCancelDO(
            RequestContext context,
            List<BaseTransactionDTO> dtos
    ) {
        if (ObjectUtils.isEmpty(dtos)) {
            return;
        }

        List<String> lockKeys = buildWarehouseLockKeys(context, dtos);

        try {
            redisLockService.executeMultiLock(lockKeys, () -> {
                itemWarehouseAllocationService.processCancelDO(context, dtos);
                return null;
            }, RETRY, WAIT_TIME);
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    private List<String> buildWarehouseLockKeys(
            RequestContext context,
            List<BaseTransactionDTO> DTOs
    ) {
        return DTOs.stream()
                .filter(this::hasWarehouseScope)
                .map(dto -> RedisLockService.LockKeyBuilder.itemWarehouse(
                        context.getCompanyId(),
                        dto.getItemCode(),
                        dto.getSiteCode(),
                        dto.getWarehouseCode()
                ))
                .distinct()
                .sorted()
                .toList();
    }

    private boolean hasWarehouseScope(BaseTransactionDTO dto) {
        return dto.getItemCode() != null
                && dto.getSiteCode() != null
                && dto.getWarehouseCode() != null;
    }


}