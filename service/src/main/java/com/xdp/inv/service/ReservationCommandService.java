package com.xdp.inv.service;

import com.xdp.lib.dto.RequestContext;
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
public class ReservationCommandService {

    private static final int RETRY = 2;   // seconds
    private static final long WAIT_TIME = 200; // seconds

    RedisLockService redisLockService;
    ItemWarehouseReservationService itemWarehouseReservationService;

    public void processSO(
            RequestContext context,
            String policy,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) {
            return;
        }

        List<String> lockKeys = buildWarehouseLockKeys(context, DTOs);

        redisLockService.executeMultiLock(lockKeys, () -> {
            itemWarehouseReservationService.processSO(context, policy, DTOs);
            return null;
        }, RETRY, WAIT_TIME);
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

        redisLockService.executeMultiLock(lockKeys, () -> {
            itemWarehouseReservationService.processCancelSO(context, policy, DTOs);
            return null;
        }, RETRY, WAIT_TIME);
    }

    public void processDO(
            RequestContext context,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) {
            return;
        }

        List<String> lockKeys = buildWarehouseLockKeys(context, DTOs);

        redisLockService.executeMultiLock(lockKeys, () -> {
            itemWarehouseReservationService.processDO(context, DTOs);
            return null;
        }, RETRY, WAIT_TIME);
    }

    public void processCancelDO(
            RequestContext context,
            List<BaseTransactionDTO> dtos
    ) {
        if (ObjectUtils.isEmpty(dtos)) {
            return;
        }

        List<String> lockKeys = buildWarehouseLockKeys(context, dtos);

        redisLockService.executeMultiLock(lockKeys, () -> {
            itemWarehouseReservationService.processCancelDO(context, dtos);
            return null;
        }, RETRY, WAIT_TIME);
    }

    private List<String> buildWarehouseLockKeys(
            RequestContext context,
            List<BaseTransactionDTO> DTOs
    ) {
        return DTOs.stream()
                .filter(this::hasWarehouseScope)
                .map(dto -> RedisLockService.LockKeyBuilder.itemWarehouse(
                        context.getCompanyId(),
                        dto.getItemId(),
                        dto.getSiteId(),
                        dto.getWarehouseId()
                ))
                .distinct()
                .sorted()
                .toList();
    }

    private boolean hasWarehouseScope(BaseTransactionDTO dto) {
        return dto.getItemId() != null
                && dto.getSiteId() != null
                && dto.getWarehouseId() != null;
    }

}