package com.xdp.inv.service;

import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemUnitUsageRepository;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.ItemUsageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * Doc snapshot su dung hang hoa tu DB theo company, bao gom Item ngung hoat dong.
 * Preflight don vi chi doc cau hinh; khong thay the kiem tra PO va kiem tra lai khi luu.
 */
@Service
@RequiredArgsConstructor
public class ItemUsageService {

    private final ItemRepo itemRepo;
    private final ItemUnitUsageRepository usageRepository;
    private final ItemExchangeService exchangeService;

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
            List<Item> items = itemRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), Set.of(itemCode));
            if (items.isEmpty()) {
                return new ItemUsageDTO(false, checkStorage, null, null, null, null, List.of(),
                        normalizedTarget, normalizedTarget == null ? null : true, null, checkInactive, null);
            }
            if (items.size() != 1) {
                throw new BusinessException(ValidationCode.item_validate_usage_query_failed);
            }
            Item item = items.getFirst();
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
                ItemUnitUsageRepository.StockBalance balance = usageRepository.findBlockingStock(
                        context.getCompanyId(), Set.of(item.getId())).get(item.getId());
                if (balance != null) {
                    inactiveMessage = MessageContext.getMessage(ValidationCode.item_validate_inactive_stock.getMsg(),
                            ItemMutationPolicy.stockArguments(item, balance));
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
                            exchangeService.previewSyncedBaseUnitChange(context, item, normalizedTarget,
                                    Boolean.TRUE.equals(item.getSerialRequired()));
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
}
