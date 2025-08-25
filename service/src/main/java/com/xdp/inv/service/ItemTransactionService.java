package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.ItemTransactionRequest;
import com.xdp.inv.dto.response.ItemSuggestResponse;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.WarehouseSiteResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemTransaction;
import com.xdp.inv.repository.ItemTransactionRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.MessageContext;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Service
@Slf4j
public class ItemTransactionService {
    @Autowired
    private ItemTransactionRepo repo;

    @Autowired
    private InvHeaderService invHeaderService;

    @Autowired
    private ItemService itemService;

    @Autowired
    private WarehouseService warehouseService;

    @Autowired
    private CodeGeneratorService codeGeneratorService;


    private void valid(RequestContext context, ItemTransactionRequest request) {
        if (request.getInvHeader() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_inv_header_required);
        }
        if (request.getItemId() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_item_id_required);
        }
        if (request.getQuantity() == null || request.getQuantity() <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_quantity_required);
        }
        if (StringUtils.isEmpty(request.getUnit())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_unit_required);
        }
        if (request.getUnitCost() == null || request.getUnitCost() < 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_unit_cost_required);
        }

    }

    @Transactional
    public Map<Long, Object> validBatch(RequestContext context, List<ItemTransactionRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_list_empty);
        }
        Map<Long, Object> errors = new ConcurrentHashMap<>();
        Map<Long, ItemTransactionRequest> idsMapping = new ConcurrentHashMap<>();
        Set<Long> warehouseIds = new HashSet<>();
        requests.forEach(request -> {
            idsMapping.put(request.getItemId(), request);
            warehouseIds.add(request.getFromWarehouse());
            warehouseIds.add(request.getToWarehouse());
        });
        Map<Long, WarehouseSiteResponse> warehouses = warehouseService.getWareHouseActive(context, warehouseIds);
        Map<Long, ItemSuggestResponse> activeExistItems = itemService.getIdActiveByIds(context, idsMapping.keySet());
        requests.forEach(request -> {
            Map<String, Object> error = valid(request, activeExistItems.keySet(), warehouses);
            if (error != null && !error.isEmpty()) {
                errors.put(request.getId(), error);
            }
            request.setItemCode(activeExistItems.get(request.getItemId()).getCode());
        });
        return errors;
    }

    public Map<String, Object> valid(ItemTransactionRequest request, Set<Long> items, Map<Long, WarehouseSiteResponse> warehouses) {
        Map<String, Object> error = new ConcurrentHashMap<>();
        if (request.getItemId() == null) {
            error.put("itemId", MessageContext.getMessage(ApplicationConstants.ValidationCode.item_transaction_item_id_required.getMsg()));
        }
        if (request.getQuantity() == null || request.getQuantity() <= 0) {
            error.put("quantity", MessageContext.getMessage(ApplicationConstants.ValidationCode.item_transaction_quantity_required.getMsg()));
        }
        if (StringUtils.isEmpty(request.getUnit())) {
            error.put("unit", MessageContext.getMessage(ApplicationConstants.ValidationCode.item_transaction_unit_required.getMsg()));
        }
        if (request.getUnitCost() == null || request.getUnitCost() < 0) {
            error.put("unitCost", MessageContext.getMessage(ApplicationConstants.ValidationCode.item_transaction_unit_cost_required.getMsg()));
        }
        if (!items.contains(request.getItemId())) {
            error.put("itemId", MessageContext.getMessage(ApplicationConstants.ValidationCode.item_not_found_or_inactive.getMsg()));
        }
        error.putAll(validWareHouse("fromWarehouse", request.getFromWarehouse(), request.getFromSite(), warehouses));
        error.putAll(validWareHouse("toWarehouse", request.getToWarehouse(), request.getToSite(), warehouses));
        return error;
    }

    public Map<String, Object> validWareHouse(String errorCode, Long warehouseId, Long siteId, Map<Long, WarehouseSiteResponse> warehouses) {
        Map<String, Object> error = new ConcurrentHashMap<>();
        if (warehouseId != null && siteId != null) {
            if (!warehouses.containsKey(warehouseId)) {
                error.put(errorCode, MessageContext.getMessage(ApplicationConstants.ValidationCode.warehouse_not_found_or_inactive.getMsg()));
            } else {
                if (!siteId.equals(warehouses.get(warehouseId).getSiteId())) {
                    error.put(errorCode, MessageContext.getMessage(ApplicationConstants.ValidationCode.warehouse_not_in_site.getMsg()));
                }
            }
        }
        return error;
    }

    @Transactional
    public List<ItemTransaction> createBatch(RequestContext context, InvHeader invHeader, boolean update, List<ItemTransactionRequest> requests) {
        try {
            List<ItemTransaction> itemTransactions = new ArrayList<>();
            Map<String, ItemTransactionRequest> mapCodes = requests.stream().filter(item -> item.getCode() != null).collect(Collectors.toMap(ItemTransactionRequest::getCode, item -> item));
            repo.getByCodes(context.getCompanyId(), mapCodes.keySet()).forEach(item -> {
                ItemTransactionRequest request = mapCodes.get(item.getCode());
                item.updateFrom(context, request);
                itemTransactions.add(item);
                requests.remove(request);
            });
            requests.forEach(request -> {
                itemTransactions.add(createItemTransaction(context, invHeader, request));
            });

            return itemTransactions;
        } catch (Exception ex) {
            throw new BusinessException(ApplicationConstants.ValidationCode.import_error);
        }
    }


    public ItemTransaction createItemTransaction(RequestContext context, InvHeader invHeader, ItemTransactionRequest request) {
        if (request.getCode() == null) {
            String code = generateCode(context, invHeader);
            request.setCode(code);
        }
        request.setInvHeader(invHeader.getId());
        return ItemTransaction.of(context, request);
    }

    /**
     * Generate item code using CategoryInfo for clear category handling
     */
    public String generateCode(RequestContext context, InvHeader request) {
        try {
            return codeGeneratorService.generateCode(context, "Transaction", null, Map.of("header", request.getCode()));
        } catch (Exception e) {
            log.error("Failed to generate item code for: {}", request.getCode(), e);
            throw new RuntimeException("Failed to generate item code: " + e.getMessage(), e);
        }
    }

    @Transactional
    public ItemTransaction create(RequestContext context, ItemTransactionRequest request) {
        valid(context, request);
        // Validate InvHeader exists
        invHeaderService.findById(context, request.getInvHeader());
        // Validate Item exists
        Item item = itemService.findById(context, request.getItemId());
        return repo.save(ItemTransaction.of(context, request, item));
    }

    @Transactional
    public ItemTransaction update(RequestContext context, Long id, ItemTransactionRequest request) {
        ItemTransaction itemTransaction = findById(context, id);
        valid(context, request);
        // Validate InvHeader exists
        invHeaderService.findById(context, request.getInvHeader());
        // Validate Item exists
        itemService.findById(context, request.getItemId());
        itemTransaction.updateFrom(context, request);
        return repo.save(itemTransaction);
    }

    @Transactional
    public void saveAll(List<ItemTransaction> transactions) {
        repo.saveAll(transactions);
    }

    @Transactional
    public ItemTransaction disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public ItemTransaction changeStatus(RequestContext context, Long id, Integer status) {
        ItemTransaction itemTransaction = findById(context, id);
        itemTransaction.changeStatus(context, status);
        return itemTransaction;
    }

    @Transactional
    public ItemTransaction enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public ItemTransaction findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(ItemTransaction.class, id));
    }

    @Transactional(readOnly = true)
    public List<ItemTransactionResponse> findByInvHeader(RequestContext context, Long invHeader) {
        return repo.getByHeader(context.getCompanyId(), invHeader);
    }


    @Transactional(readOnly = true)
    public Map<Long, List<ItemTransactionResponse>> getByHeaders(RequestContext context, Set<Long> invHeaders) {
        return repo.getByHeaders(context.getCompanyId(), invHeaders).collect(Collectors.groupingBy(ItemTransactionResponse::getInvHeader));
    }


    @Transactional(readOnly = true)
    public List<ItemTransaction> findByItemId(RequestContext context, Long itemId) {
        return repo.findByCompanyIdAndItemId(context.getCompanyId(), itemId);
    }

    @Transactional(readOnly = true)
    public List<ItemTransaction> findByState(RequestContext context, String state) {
        return repo.findByCompanyIdAndState(context.getCompanyId(), state);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransaction> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransactionResponse> getAllByInvHeader(RequestContext context, Long invHeader, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndInvHeader(context.getCompanyId(), invHeader, keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransaction> getAllByItemId(RequestContext context, Long itemId, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndItemId(context.getCompanyId(), itemId, keyword, status, pageable);
    }
}
