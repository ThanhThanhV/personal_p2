package com.xdp.inv.service;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationPolicy;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AllocationCommandService {

    private static final int RETRY = 2;   // seconds
    private static final long WAIT_TIME = 200; // seconds

    RedisLockService redisLockService;
    ItemWarehouseAllocationService itemWarehouseAllocationService;
    ItemService items;
    SiteService sites;
    WarehouseService warehouses;
    WarehouseLocationService locations;

    public void processSO(
            RequestContext context,
            String policy,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs) || AllocationPolicy.fromValue(policy) != AllocationPolicy.AUTO) {
            return;
        }

        normalizeCodes(context, DTOs, true);
        List<String> lockKeys = new ArrayList<>(buildWarehouseLockKeys(context, DTOs));
        addSourceLocks(context, DTOs, lockKeys, AllocationType.SO);

        try {
            redisLockService.executeMultiLock(lockKeys, () -> {
                itemWarehouseAllocationService.processSO(context, policy, DTOs);
                return null;
            }, RETRY, WAIT_TIME);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    public void processCancelSO(
            RequestContext context,
            String policy,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs) || AllocationPolicy.fromValue(policy) != AllocationPolicy.AUTO) {
            return;
        }

        normalizeCodes(context, DTOs);
        List<String> lockKeys = new ArrayList<>(buildWarehouseLockKeys(context, DTOs));
        addSourceLocks(context, DTOs, lockKeys, AllocationType.SO);

        try {
            redisLockService.executeMultiLock(lockKeys, () -> {
                itemWarehouseAllocationService.processCancelSO(context, policy, DTOs);
                return null;
            }, RETRY, WAIT_TIME);
        } catch (BusinessException e) {
            throw e;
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

        normalizeCodes(context, DTOs);
        List<String> lockKeys = new ArrayList<>(buildWarehouseLockKeys(context, DTOs));
        addSourceLocks(context, DTOs, lockKeys, AllocationType.DO);

        try {
            redisLockService.executeMultiLock(lockKeys, () -> {
                itemWarehouseAllocationService.processDO(context, DTOs);
                return null;
            }, RETRY, WAIT_TIME);
        } catch (BusinessException e) {
            throw e;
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

        normalizeCodes(context, dtos);
        List<String> lockKeys = new ArrayList<>(buildWarehouseLockKeys(context, dtos));
        addSourceLocks(context, dtos, lockKeys, AllocationType.DO);

        try {
            redisLockService.executeMultiLock(lockKeys, () -> {
                itemWarehouseAllocationService.processCancelDO(context, dtos);
                return null;
            }, RETRY, WAIT_TIME);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(e.getMessage());
        }
    }

    private List<String> buildWarehouseLockKeys(
            RequestContext context,
            List<BaseTransactionDTO> DTOs
    ) {
        List<String> keys = new ArrayList<>();
        for (BaseTransactionDTO dto : DTOs) {
            if (hasWarehouseScope(dto)) {
                keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(context.getCompanyId(),
                        dto.getItemCode(), dto.getSiteCode(), dto.getWarehouseCode()));
                // Giữ key theo mã cũ và bổ sung key ID nội bộ giống workflow GI.
                keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(context.getCompanyId(),
                        dto.getItemId(), dto.getSiteId(), dto.getWarehouseId(), dto.getLocationId()));
            }
        }
        return keys.stream().distinct().sorted().toList();
    }

    private void addSourceLocks(RequestContext context, List<BaseTransactionDTO> dtos, List<String> keys,
                                AllocationType type) {
        // Khóa dòng nguồn theo header để gửi lại cùng SO không tạo giữ ở bucket khác.
        // DO dùng cùng namespace với lưu/gửi/ghi sổ GI–DO, giữ khóa nguồn tới hết command.
        dtos.stream().map(BaseTransactionDTO::getHeaderCode).filter(StringUtils::hasText)
                .distinct().map(code -> RedisLockService.LockKeyBuilder.wmsSourceHeader(
                        context.getCompanyId(), type.getValue(), code)).forEach(keys::add);
    }

    private void normalizeCodes(RequestContext context, List<BaseTransactionDTO> dtos) {
        normalizeCodes(context, dtos, false);
    }

    private void normalizeCodes(RequestContext context, List<BaseTransactionDTO> dtos, boolean reserveSo) {
        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();

        // Gom cả bốn nhóm mã trong một lượt; không gọi master-data ở vòng đọc hoặc vòng chuẩn hóa bên dưới.
        for (BaseTransactionDTO dto : dtos) {
            if (dto.getItemCode() != null) {
                itemCodes.add(dto.getItemCode());
            }
            if (dto.getSiteCode() != null) {
                siteCodes.add(dto.getSiteCode());
            }
            if (dto.getWarehouseCode() != null) {
                warehouseCodes.add(dto.getWarehouseCode());
            }
            if (StringUtils.hasText(dto.getLocationCode())) {
                locationCodes.add(dto.getLocationCode());
            }
        }

        Map<String, ItemDTO> itemMap = items.findMapByCodes(context, itemCodes);
        Map<String, SiteDTO> siteMap = sites.findMapByCodes(context, siteCodes);
        Map<String, WarehouseDTO> warehouseMap = warehouses.findMapByCodes(context, warehouseCodes);
        Map<String, WarehouseLocationDTO> locationMap = reserveSo || locationCodes.isEmpty()
                ? Map.of() : locations.findMapByCodes(context, locationCodes);

        // ID master-data bên ngoài không phải identity của Inventory; resolve cả batch trước khi khóa.
        for (BaseTransactionDTO dto : dtos) {
            ItemDTO item = itemMap.get(dto.getItemCode());
            SiteDTO site = siteMap.get(dto.getSiteCode());
            WarehouseDTO warehouse = warehouseMap.get(dto.getWarehouseCode());
            if (reserveSo) {
                // Kiểm cả dữ liệu vị trí gốc trước khi normalize có thể xóa ID vị trí không kèm mã.
                SoReservationRules.validate(dto, item, site, warehouse);
            }
            if (item == null || site == null || warehouse == null) {
                throw new BusinessException(ValidationCode.inv_header_validate_required_warehouse_code);
            }
            dto.setItemId(item.getId());
            dto.setSiteId(site.getId());
            dto.setWarehouseId(warehouse.getId());

            if (reserveSo) {
                // Alias locationCode=warehouseCode của contract cũ vẫn là cấp kho.
                dto.setLocationId(null);
            } else if (dto.getLocationCode() != null && !dto.getLocationCode().isBlank()) {
                WarehouseLocationDTO location = locationMap.get(dto.getLocationCode());
                if (location == null || !warehouse.getId().equals(location.getWarehouseId())) {
                    throw new BusinessException(ValidationCode.inv_header_validate_required_warehouse_code);
                }
                dto.setLocationId(location.getId());
            } else {
                dto.setLocationId(null);
            }
        }
    }

    private boolean hasWarehouseScope(BaseTransactionDTO dto) {
        return dto.getItemCode() != null
                && dto.getSiteCode() != null
                && dto.getWarehouseCode() != null;
    }

}
