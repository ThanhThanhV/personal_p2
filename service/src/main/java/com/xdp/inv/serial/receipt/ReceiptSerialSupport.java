package com.xdp.inv.serial.receipt;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialInventoryState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
class ReceiptSerialSupport {

    private final InvTransactionRepo transactionRepository;
    private final ItemRepo itemRepository;

    List<InvTransaction> loadTransactions(Long companyId, Long headerId) {
        return transactionRepository.findByCompanyIdAndInvHeaderId(companyId, headerId).toList();
    }

    Map<Long, Item> loadItems(Long companyId, List<InvTransaction> transactions) {
        Set<Long> itemIds = transactions.stream()
                .map(InvTransaction::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        return itemRepository.findAllByCompanyIdAndIdIn(companyId, itemIds).stream()
                .collect(Collectors.toMap(Item::getId, Function.identity()));
    }

    Item requireItem(InvTransaction transaction, Map<Long, Item> itemById) {
        if (transaction.getItemId() == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_required_item_id,
                    transaction.getId());
        }
        Item item = itemById.get(transaction.getItemId());
        if (item == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_not_found_item,
                    transaction.getId());
        }
        return item;
    }

    int requireSerialQuantity(BigDecimal quantity) {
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

    InvTransactionSerial createDraftHistory(InvTransaction transaction, Serial serial) {
        return InvTransactionSerial.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(serial.getCompanyId())
                .headerId(transaction.getInvHeaderId())
                .transactionId(transaction.getId())
                .itemId(transaction.getItemId())
                .serialId(serial.getId())
                .quantity(BigDecimal.ONE)
                .siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId())
                .locationId(transaction.getLocationId())
                .lotId(transaction.getLotId())
                .state(SerialState.DRAFT.getValue())
                .build();
    }

    SerialInventory createInventory(
            RequestContext context,
            InvTransaction transaction,
            Serial serial
    ) {
        return SerialInventory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .serialId(serial.getId())
                .itemId(serial.getItemId())
                .siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId())
                .locationId(transaction.getLocationId())
                .lotId(transaction.getLotId())
                .quantity(BigDecimal.ONE)
                .state(SerialInventoryState.AVAILABLE.getValue())
                .build();
    }

    Long normalizeLotId(Long lotId) {
        return lotId == null || lotId == 0L ? null : lotId;
    }
}
