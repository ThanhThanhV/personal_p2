package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.ItemTransactionRequest;
import com.xdp.inv.dto.response.ItemSuggestResponse;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.WarehouseSiteResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemTransaction;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemTransactionRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.SnowflakeId;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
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
    private TenantManager tenantManager;

    @Autowired
    private CodeGeneratorService codeGeneratorService;

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ItemRepo itemRepo;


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
    public Map<Long, Object> validBatch(RequestContext context, InvHeader invHeader, List<ItemTransactionRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_list_empty);
        }
        Map<Long, Object> errors = new ConcurrentHashMap<>();
        Map<Long, ItemTransactionRequest> idsMapping = new ConcurrentHashMap<>();
        Set<Long> warehouseIds = new HashSet<>();
        requests.forEach(request -> {
            request.setInvHeader(invHeader.getId());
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
    public Map<Long, Object> createBatch(RequestContext context, InvHeader invHeader, List<ItemTransactionRequest> requests) {
        try {
            Map<Long, Object> errors = validBatch(context, invHeader, requests);
            if (errors != null && !errors.isEmpty()) {
                return errors;
            }
            AtomicInteger index = new AtomicInteger(0);
            List<ItemTransaction> itemTransactions = new ArrayList<>();
            generateCode(context, invHeader, requests.size()).forEach(code -> {
                ItemTransactionRequest request = requests.get(index.getAndAdd(1));
                itemTransactions.add(ItemTransaction.of(context, request, code));
            });
            repo.saveAll(itemTransactions);
        } catch (Exception ex) {
            throw new BusinessException(ApplicationConstants.ValidationCode.import_error);
        }
        return Map.of();
    }

    /**
     * Generate item code using CategoryInfo for clear category handling
     */
    public List<String> generateCode(RequestContext context, InvHeader invHeader, int count) {
        try {
            return codeGeneratorService.generateCodes(context, "Transaction", null, count, Map.of("header", invHeader.getCode()));
        } catch (Exception e) {
            log.error("Failed to generate item code for: {}", invHeader.getCode(), e);
            throw new RuntimeException("Failed to generate item code: " + e.getMessage(), e);
        }
    }

    private void insertBatchWithJdbcTemplate(RequestContext context, List<ItemTransaction> requests) throws Exception {
        String sql = "INSERT INTO item_transaction (" +
                "id,code, company_id, inv_header, item_id,item_code, from_site, from_warehouse, " +
                "to_site, to_warehouse, quantity, unit, unit_cost, total_amount, state, " +
                "create_by, update_by, create_date, modified_date, status) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        tenantManager.setCurrentTenant(context.getCompanyId().toString());
        // Prepare batch parameters
        List<Object[]> batchArgs = new ArrayList<>();
        requests.forEach(request -> {
            Object[] args = {
                    SnowflakeId.getInstance().nextId(),   // id
                    request.getCode(),
                    context.getCompanyId(),               // company_id
                    request.getInvHeader(),               // inv_header
                    request.getItemId(),                  // item_id
                    request.getItemCode(),                  // item_id
                    request.getFromSite(),                // from_site
                    request.getFromWarehouse(),           // from_warehouse
                    request.getToSite(),                  // to_site
                    request.getToWarehouse(),             // to_warehouse
                    request.getQuantity(),                // quantity
                    request.getUnit(),                    // unit
                    request.getUnitCost(),                // unit_cost
                    request.getTotalAmount(),             // total_amount
                    request.getState(),                   // state
                    context.getRequester(),               // create_by
                    context.getRequester(),               // update_by
                    context.getRequestTime(),             // create_date
                    context.getRequestTime(),             // modified_date
                    ApplicationConstants.ENTITY_ACTIVE   // status
            };
            batchArgs.add(args);
        });
        jdbcTemplate.batchUpdate(sql, batchArgs);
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
