package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.service.support.ItemBaseUnitChangePlanner;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.inv.repository.ItemUnitUsageRepository;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.ItemUsageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.Objects;

/**
 * Doc snapshot su dung hang hoa tu DB theo company, bao gom Item ngung hoat dong.
 * Preflight don vi chi doc cau hinh; khong thay the kiem tra PO va kiem tra lai khi luu.
 */
@Service
@RequiredArgsConstructor
public class ItemUsageService {

    private final MdInventoryCatalog mdCatalog;
    private final ItemUnitUsageRepository usageRepository;
    private final ScmProperties scmProperties;
    private final UnitSharedService unitSharedService;

    /**
     * Kiem tra phieu kho, cac nguon kho va kha nang doi don vi neu co yeu cau.
     * Ket qua bi chan doi don vi van la snapshot thanh cong, kem ly do cho caller.
     *
     * @param context company va nguoi goi
     * @param itemCode ma hang hoa trong company, khong dung ID lien service
     * @param checkStorage true de kiem tra bay nguon kho; false chi kiem tra phieu
     * @param targetUnit don vi dich tuy chon, chi dung khi checkStorage=true
     * @return snapshot hien tai; found=false chi xac nhan Item chua co tai Inventory
     * @throws BusinessException neu request sai hoac khong doc duoc snapshot tin cay
     */
    @Transactional(readOnly = true)
    public ItemUsageDTO check(
            RequestContext context,
            String itemCode,
            boolean checkStorage,
            String targetUnit
    ) {
        return check(context, itemCode, checkStorage, targetUnit, false);
    }

    /** Ngung su dung kiem tra phieu va so du; cac co lich su chi chan doi don vi. */
    @Transactional(readOnly = true)
    public ItemUsageDTO check(
            RequestContext context, String itemCode, boolean checkStorage, String targetUnit, boolean checkInactive
    ) {
        if (itemCode == null || itemCode.isBlank()) {
            throw new BusinessException(ValidationCode.item_validate_usage_request_invalid);
        }
        String normalizedTarget = targetUnit == null ? null : CodeValidator.validateAndNormalizeUnit(targetUnit);
        if (normalizedTarget != null && !checkStorage) {
            throw new BusinessException(ValidationCode.item_validate_usage_request_invalid);
        }
        try {
            // MD gọi guard mutation; endpoint đọc MD không chạy guard nên không tạo vòng gọi mutation.
            ItemDTO item = mdCatalog.itemsByCodes(context, Set.of(itemCode)).get(itemCode);
            if (item == null) {
                return new ItemUsageDTO(false, checkStorage, null, null, null, null, List.of(),
                        normalizedTarget, normalizedTarget == null ? null : true, null, checkInactive, null);
            }
            ItemUnitUsageRepository.Usage usage = usageRepository.findUsage(
                    context.getCompanyId(),
                    Set.of(item.getId()),
                    checkStorage ? Set.of(item.getId()) : Set.of()
            ).get(item.getId());
            if (usage == null) {
                throw new BusinessException(ValidationCode.item_validate_usage_query_failed);
            }
            Boolean unitChangeValid = null;
            String unitChangeMessage = null;
            String inactiveMessage = null;
            if (checkInactive) {
                ItemUnitUsageRepository.StockBalance balance = findBlockingStock(context, Set.of(item.getId())).get(item.getId());
                if (balance != null) {
                    inactiveMessage = MessageContext.getMessage(ValidationCode.item_validate_inactive_stock.getMsg(),
                            new Object[]{item.getCode(), Objects.toString(balance.warehouseCode(), "-"),
                                    balance.onHand() == null ? "0" : balance.onHand().toPlainString(),
                                    balance.allocated() == null ? "0" : balance.allocated().toPlainString(),
                                    Objects.toString(balance.lotCode(), "-"),
                                    balance.available() == null ? "0" : balance.available().toPlainString()});
                }
            }
            if (normalizedTarget != null) {
                unitChangeValid = true;
                // Giu nguyen don vi la echo hop le, ke ca Item da co du lieu su dung.
                if (!normalizedTarget.equals(CodeValidator.normalizeUnit(item.getUnit()))) {
                    if (usage.headerCode() != null || !usage.storageSources().isEmpty()) {
                        unitChangeValid = false;
                        unitChangeMessage = MessageContext.getMessage(
                                ValidationCode.item_mutation_blocked.getMsg(),
                                new Object[]{item.getCode()});
                    } else {
                        try {
                            ItemDTO configuration = mdCatalog.itemsWithExchangesByIds(
                                    context, Set.of(item.getId())).get(item.getId());
                            if (configuration == null) {
                                throw new BusinessException(ValidationCode.item_validate_usage_query_failed);
                            }
                            List<ItemExchangeRequest> rules = configuration.getExchanges().stream()
                                    .filter(row -> Objects.equals(row.getStatus(), ApplicationConstants.ENTITY_ACTIVE))
                                    .map(row -> ItemExchangeRequest.builder().fromUnit(row.getFromUnit())
                                            .toUnit(row.getToUnit()).rate(row.getRate())
                                            .wholeQuantityOnly(row.getWholeQuantityOnly()).lock(row.getLock()).build())
                                    .toList();
                            Map<String, ?> units = unitSharedService.getUnitByCompany(context.getCompanyId());
                            ItemBaseUnitChangePlanner.prepareValidated(configuration, normalizedTarget,
                                    Boolean.TRUE.equals(configuration.getSerialRequired()), rules,
                                    units == null ? Set.of() : units.keySet(),
                                    scmProperties.getItemExchange().isBidirectionalEnabledForCompany(context.getCompanyId()));
                        } catch (BusinessException exception) {
                            unitChangeValid = false;
                            unitChangeMessage = exception.getMessage();
                        }
                    }
                }
            }
            return new ItemUsageDTO(true, checkStorage, item.getUnit(), item.getPricingMethod(),
                    usage.headerCode(), usage.status(),
                    usage.storageSources().stream().map(Enum::name).toList(),
                    normalizedTarget, unitChangeValid, unitChangeMessage, checkInactive, inactiveMessage);
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            BusinessException failure = new BusinessException(ValidationCode.item_validate_usage_query_failed);
            failure.addSuppressed(exception);
            throw failure;
        }
    }

    /** Một batch MD cho mã kho; số dư và lô luôn lấy từ Inventory. */
    @Transactional(readOnly = true)
    public Map<Long, ItemUnitUsageRepository.StockBalance> findBlockingStock(RequestContext context, Set<Long> itemIds) {
        Map<Long, ItemUnitUsageRepository.StockBalance> balances = usageRepository.findBlockingStock(
                context.getCompanyId(), itemIds);
        Set<Long> warehouseIds = new LinkedHashSet<>();
        for (ItemUnitUsageRepository.StockBalance balance : balances.values()) {
            if (balance.warehouseId() != null) {
                warehouseIds.add(balance.warehouseId());
            }
        }
        if (warehouseIds.isEmpty()) {
            return balances;
        }
        Map<Long, WarehouseDTO> warehouses = mdCatalog.warehousesByIds(context, warehouseIds);
        Map<Long, ItemUnitUsageRepository.StockBalance> result = new LinkedHashMap<>();
        for (Map.Entry<Long, ItemUnitUsageRepository.StockBalance> entry : balances.entrySet()) {
            ItemUnitUsageRepository.StockBalance balance = entry.getValue();
            WarehouseDTO warehouse = balance.warehouseId() == null ? null : warehouses.get(balance.warehouseId());
            result.put(entry.getKey(), new ItemUnitUsageRepository.StockBalance(
                    warehouse == null ? null : warehouse.getCode(), balance.onHand(), balance.allocated(),
                    balance.lotCode(), balance.available(), balance.warehouseId()));
        }
        return result;
    }

}
