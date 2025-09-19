package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.lib.exceptions.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class ItemExchangeService {

    private final ItemExchangeRepo itemExchangeRepo;

    @Transactional
    public ItemExchange create(RequestContext context, ItemExchangeRequest request) {
        validateUnique(context, request);
        // Create a temporary Item object for the factory method
        Item tempItem = new Item();
        tempItem.setId(request.getItemId());
        ItemExchange entity = ItemExchange.of(context, tempItem, request);
        return itemExchangeRepo.save(entity);
    }

    @Transactional
    public ItemExchange update(RequestContext context, Long id, ItemExchangeRequest request) {
        ItemExchange existing = findById(context, id);
        // If changing unique tuple, ensure uniqueness
        if (!existing.getItemId().equals(request.getItemId()) ||
                !existing.getFromUnit().equals(request.getFromUnit()) ||
                !existing.getToUnit().equals(request.getToUnit())) {
            validateUnique(context, request);
        }
        existing.updateFrom(context, request);
        return itemExchangeRepo.save(existing);
    }

    @Transactional
    public ItemExchange changeStatus(RequestContext context, Long id, Integer status) {
        ItemExchange existing = findById(context, id);
        existing.changeStatus(context, status);
        return itemExchangeRepo.save(existing);
    }

    @Transactional(readOnly = true)
    public ItemExchange findById(RequestContext context, Long id) {
        return itemExchangeRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(ItemExchange.class, id));
    }

    @Transactional(readOnly = true)
    public List<ItemExchange> listActiveByItem(RequestContext context, Long itemId) {
        return itemExchangeRepo.findActiveByItem(context.getCompanyId(), itemId);
    }

    /**
     * Convert quantity from one unit to another using exchange rates
     * @param context Request context
     * @param itemId Item ID
     * @param fromUnit Source unit
     * @param toUnit Target unit
     * @param quantity Quantity to convert
     * @return Converted quantity
     */
    @Transactional(readOnly = true)
    public Double convertQuantity(RequestContext context, Long itemId, String fromUnit, String toUnit, Double quantity) {
        if (quantity == null || quantity <= 0) {
            return 0.0;
        }

        // If same unit, return as is
        if (fromUnit.equals(toUnit)) {
            return quantity;
        }

        // Find direct conversion rate
        Optional<ItemExchange> directExchange = itemExchangeRepo.findByUnique(
                context.getCompanyId(), itemId, fromUnit, toUnit);
        
        if (directExchange.isPresent()) {
            Double rate = directExchange.get().getRate();
            if (rate != null && rate > 0) {
                return quantity * rate;
            }
        }

        // Find reverse conversion rate (toUnit -> fromUnit)
        Optional<ItemExchange> reverseExchange = itemExchangeRepo.findByUnique(
                context.getCompanyId(), itemId, toUnit, fromUnit);
        
        if (reverseExchange.isPresent()) {
            Double rate = reverseExchange.get().getRate();
            if (rate != null && rate > 0) {
                return quantity / rate;
            }
        }

        // If no direct conversion found, try to find through base unit
        List<ItemExchange> itemExchanges = itemExchangeRepo.findActiveByItem(context.getCompanyId(), itemId);
        
        // Try to find path: fromUnit -> baseUnit -> toUnit
        for (ItemExchange exchange : itemExchanges) {
            if (fromUnit.equals(exchange.getFromUnit())) {
                // Found fromUnit -> someUnit, try to find someUnit -> toUnit
                Optional<ItemExchange> secondExchange = itemExchangeRepo.findByUnique(
                        context.getCompanyId(), itemId, exchange.getToUnit(), toUnit);
                
                if (secondExchange.isPresent()) {
                    Double firstRate = exchange.getRate();
                    Double secondRate = secondExchange.get().getRate();
                    if (firstRate != null && firstRate > 0 && secondRate != null && secondRate > 0) {
                        return quantity * firstRate * secondRate;
                    }
                }
            }
        }

        // Try reverse path: fromUnit -> someUnit <- toUnit
        for (ItemExchange exchange : itemExchanges) {
            if (toUnit.equals(exchange.getFromUnit())) {
                // Found toUnit -> someUnit, try to find fromUnit -> someUnit
                Optional<ItemExchange> secondExchange = itemExchangeRepo.findByUnique(
                        context.getCompanyId(), itemId, fromUnit, exchange.getToUnit());
                
                if (secondExchange.isPresent()) {
                    Double firstRate = secondExchange.get().getRate();
                    Double secondRate = exchange.getRate();
                    if (firstRate != null && firstRate > 0 && secondRate != null && secondRate > 0) {
                        return quantity * firstRate / secondRate;
                    }
                }
            }
        }

        log.warn("No conversion rate found for item {} from {} to {}", itemId, fromUnit, toUnit);
        return quantity; // Return original quantity if no conversion found
    }

    /**
     * Get all possible units for an item (including base unit and exchange units)
     * @param context Request context
     * @param itemId Item ID
     * @return List of available units
     */
    @Transactional(readOnly = true)
    public List<String> getAvailableUnits(RequestContext context, Long itemId) {
        List<ItemExchange> exchanges = itemExchangeRepo.findActiveByItem(context.getCompanyId(), itemId);
        
        return exchanges.stream()
                .flatMap(exchange -> List.of(exchange.getFromUnit(), exchange.getToUnit()).stream())
                .distinct()
                .sorted()
                .toList();
    }

    private void validateUnique(RequestContext context, ItemExchangeRequest request) {
        itemExchangeRepo.findByUnique(context.getCompanyId(), request.getItemId(), 
                request.getFromUnit(), request.getToUnit())
                .ifPresent(e -> {
                    throw new RuntimeException("Item exchange already exists for item, fromUnit and toUnit");
                });
    }
}
