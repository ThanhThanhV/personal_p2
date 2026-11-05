package com.xdp.inv.serial.support;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Cac quy tac dung chung khi tai transaction/item va kiem tra quantity serial.
 * Quantity phai duong va la so nguyen vi moi serial luon dai dien dung mot don vi.
 */
@Component
@RequiredArgsConstructor
public class SerialTransactionSupport {

    public static int requireWholeQuantity(java.math.BigDecimal quantity) {
        if (quantity == null) {
            throw new BusinessException(ValidationCode.serial_validate_required_quantity);
        }
        try {
            int value = quantity.intValueExact();
            if (value <= 0) {
                throw new BusinessException(ValidationCode.serial_validate_invalid_quantity_positive);
            }
            return value;
        } catch (ArithmeticException exception) {
            throw new BusinessException(ValidationCode.serial_validate_invalid_quantity_integer);
        }
    }

    private final InvTransactionRepo transactionRepository;
    private final MdInventoryCatalog mdCatalog;

    public List<InvTransaction> loadTransactions(Long companyId, Long headerId) {
        return transactionRepository.findByCompanyIdAndInvHeaderId(companyId, headerId).toList();
    }

    public Map<Long, ItemDTO> loadItems(RequestContext context, List<InvTransaction> transactions) {
        Set<Long> itemIds = transactions.stream()
                .map(InvTransaction::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        // Cấu hình serial là cấu hình Item tại MD; Kho giữ transaction/reservation/snapshot.
        return mdCatalog.itemsByIds(context, itemIds);
    }

    public ItemDTO requireItem(InvTransaction transaction, Map<Long, ItemDTO> itemById) {
        if (transaction.getItemId() == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_required_item_id,
                    transaction.getId());
        }
        ItemDTO item = itemById.get(transaction.getItemId());
        if (item == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_not_found_item,
                    transaction.getId());
        }
        return item;
    }

    public int requireQuantity(BigDecimal quantity) {
        if (quantity == null) {
            throw new BusinessException(ValidationCode.serial_validate_required_quantity);
        }
        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ValidationCode.serial_validate_invalid_quantity_positive);
        }
        if (quantity.stripTrailingZeros().scale() > 0) {
            throw new BusinessException(ValidationCode.serial_validate_invalid_quantity_integer);
        }
        return quantity.intValueExact();
    }

    public Long normalizeLotId(Long lotId) {
        return lotId == null || lotId == 0L ? null : lotId;
    }
}
