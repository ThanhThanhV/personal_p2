package com.xdp.inv.integration;

import com.xdp.inv.config.ItemExchangeProperties;
import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.support.ItemExchangeBidirectionalGraph;
import com.xdp.inv.service.support.ItemExchangeConversionEngine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Quy đổi số lượng nghiệp vụ trên cấu hình MD, giữ cờ hai chiều theo company của Inventory. */
@Service
public class MdItemExchangeService {

    private final MdInventoryCatalog mdCatalog;
    private final ItemExchangeProperties properties;

    public MdItemExchangeService(MdInventoryCatalog mdCatalog, ScmProperties scmProperties) {
        this.mdCatalog = mdCatalog;
        this.properties = scmProperties.getItemExchange();
    }

    public Map<Long, ItemDTO> loadMdItemsWithExchanges(RequestContext context, Set<Long> ids) {
        return mdCatalog.itemsWithExchangesByIds(context, ids);
    }

    public Optional<ItemDTO> loadMdItemWithExchanges(RequestContext context, Long id) {
        return id == null ? Optional.empty()
                : Optional.ofNullable(loadMdItemsWithExchanges(context, Set.of(id)).get(id));
    }

    public Optional<ItemDTO> loadMdItemWithExchanges(RequestContext context, String code) {
        return code == null || code.isBlank() ? Optional.empty()
                : Optional.ofNullable(mdCatalog.itemsWithExchangesByCodes(context, Set.of(code)).get(code));
    }

    public boolean isBidirectionalEnabled(Long companyId) {
        return properties.isBidirectionalEnabledForCompany(companyId);
    }

    public BigDecimal calculateBaseQuantity(RequestContext context, InvTransaction transaction) {
        ItemDTO item = requireItem(loadMdItemWithExchanges(context, transaction.getItemId()));
        return Objects.equals(transaction.getUnit(), item.getUnit()) ? transaction.getQuantity()
                : convertQuantity(context, item.getCode(), transaction.getUnit(), item.getUnit(),
                        transaction.getQuantity(), item);
    }

    public BigDecimal convertQuantity(RequestContext context, String code, String fromUnit, BigDecimal quantity) {
        ItemDTO item = requireItem(loadMdItemWithExchanges(context, code));
        return convertQuantity(context, code, fromUnit, quantity, item);
    }

    public BigDecimal convertQuantity(RequestContext context, String code, String fromUnit,
                                      BigDecimal quantity, ItemDTO item) {
        if (item == null) {
            throw new BusinessException(ValidationCode.item_exchange_item_config_missing, code);
        }
        if (item.getUnit() == null || item.getUnit().isEmpty()) {
            throw new BusinessException(ValidationCode.item_exchange_base_unit_missing, code);
        }
        return convertQuantity(context, code, fromUnit, item.getUnit(), quantity, item);
    }

    public BigDecimal convertQuantity(RequestContext context, String code, String fromUnit,
                                      String toUnit, BigDecimal quantity) {
        return convertQuantity(context, code, fromUnit, toUnit, quantity,
                requireItem(loadMdItemWithExchanges(context, code)));
    }

    public BigDecimal convertQuantity(RequestContext context, Long id, String fromUnit,
                                      String toUnit, BigDecimal quantity) {
        return convert(context.getCompanyId(), id, fromUnit, toUnit, quantity,
                requireItem(loadMdItemWithExchanges(context, id)));
    }

    /** Luồng batch truyền snapshot đã nạp, chỉ tính trong bộ nhớ. */
    public BigDecimal convertQuantity(Long id, String fromUnit, String toUnit, BigDecimal quantity, ItemDTO item) {
        return convert(item == null ? null : item.getCompanyId(), id, fromUnit, toUnit, quantity, item);
    }

    public BigDecimal convertQuantity(RequestContext context, String code, String fromUnit,
                                      String toUnit, BigDecimal quantity, ItemDTO item) {
        return convert(context.getCompanyId(), code, fromUnit, toUnit, quantity, item);
    }

    private BigDecimal convert(Long companyId, Object reference, String fromUnit,
                               String toUnit, BigDecimal quantity, ItemDTO item) {
        if (isBidirectionalEnabled(companyId)) {
            return ItemExchangeBidirectionalGraph.compile(item).convert(fromUnit, toUnit, quantity);
        }
        return ItemExchangeConversionEngine.convert(reference, fromUnit, toUnit, quantity, item);
    }

    public Map<String, BigDecimal> convertQuantities(ItemDTO item, BigDecimal quantity) {
        if (isBidirectionalEnabled(item == null ? null : item.getCompanyId())) {
            return ItemExchangeBidirectionalGraph.compile(item).convertToAll(item.getUnit(), quantity);
        }
        return ItemExchangeConversionEngine.convertDirectFromBase(item, quantity);
    }

    public Map<String, BigDecimal> convertToAllUnits(
            RequestContext context, String code, BigDecimal quantity, String fromUnit) {
        Optional<ItemDTO> selected = loadMdItemWithExchanges(context, code);
        if (selected.isEmpty()) {
            return Map.of();
        }
        ItemDTO item = selected.get();
        if (isBidirectionalEnabled(context.getCompanyId())) {
            String source = fromUnit == null || fromUnit.isBlank() ? item.getUnit() : fromUnit;
            return ItemExchangeBidirectionalGraph.compile(item).convertToAll(source, quantity);
        }
        return ItemExchangeConversionEngine.convertToAll(item, quantity, fromUnit);
    }

    private ItemDTO requireItem(Optional<ItemDTO> selected) {
        return selected.orElseThrow(() -> new BusinessException(ValidationCode.item_not_found_or_inactive));
    }
}
