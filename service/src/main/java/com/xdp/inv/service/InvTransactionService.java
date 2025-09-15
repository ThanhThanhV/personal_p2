package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvTransactionRequest;
import com.xdp.inv.dto.request.LotPickRequest;
import com.xdp.inv.dto.response.*;
import com.xdp.inv.dto.search.BasicSearch;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotActionRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
@Slf4j
public class InvTransactionService {
    @Autowired
    private InvTransactionRepo repo;

    @Autowired
    private ItemService itemService;

    @Autowired
    private LotService lotService;

    @Autowired
    private WarehouseService warehouseService;

    @Autowired
    private CodeGeneratorService codeGeneratorService;
    @Autowired
    private InvAccountingService invAccountingService;
    private LotTransactionService lotTransactionService;
    private InvHeaderService invHeaderService;
    @Autowired
    private LotActionRepo lotActionRepo;

    private void valid(RequestContext context, InvTransactionRequest request) {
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
    public Map<Long, Object> validBatch(RequestContext context, List<InvTransactionRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_list_empty);
        }
        Map<Long, Object> errors = new ConcurrentHashMap<>();
        Map<Long, InvTransactionRequest> idsMapping = new ConcurrentHashMap<>();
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

    public Map<String, Object> valid(InvTransactionRequest request, Set<Long> items, Map<Long, WarehouseSiteResponse> warehouses) {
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
    public List<InvTransaction> createBatch(RequestContext context, InvHeader invHeader, boolean update, List<InvTransactionRequest> requests) {
        try {
            List<InvTransaction> itemTransactions = new ArrayList<>();
            Map<String, InvTransactionRequest> mapCodes = requests.stream().filter(item -> item.getCode() != null).collect(Collectors.toMap(InvTransactionRequest::getCode, item -> item));
            repo.getByCodes(context.getCompanyId(), mapCodes.keySet()).forEach(item -> {
                InvTransactionRequest request = mapCodes.get(item.getCode());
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


    public InvTransaction createItemTransaction(RequestContext context, InvHeader invHeader, InvTransactionRequest request) {
        if (request.getCode() == null) {
            String code = generateCode(context, invHeader);
            request.setCode(code);
        }
        request.setInvHeader(invHeader.getId());
        return InvTransaction.of(context, request);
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
    public InvTransaction create(RequestContext context, InvTransactionRequest request) {
        valid(context, request);
        // Validate InvHeader exists
        InvHeader invHeader = getInvHeaderService().findById(context, request.getInvHeader());

        if (request.getCode() == null) {
            String code = generateCode(context, invHeader);
            request.setCode(code);
        }


        // Validate Item exists
        Item item = itemService.findById(context, request.getItemId());
        InvTransaction invTransaction = repo.save(InvTransaction.of(context, request, item));
        //todo xử lý loại giao dịch GI,GR
        if (invHeader.getTransaction().equals("GI")) {
            lotService.reserveLotPick(context, LotPickRequest.pickGoodsReceiver(invHeader, invTransaction, item, request.getPickItems()));
        }

        if (request.getAccount() != null) {
            invAccountingService.createOrUpdateBatch(context, invTransaction, request.getAccount());
        }
        return invTransaction;
    }

    @Transactional
    public void createList(RequestContext context, InvHeader invHeader, List<InvTransactionRequest> transactionRequests) {
        if (ObjectUtils.isEmpty(invHeader)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_inv_header_required);
        }
        if (ObjectUtils.isEmpty(transactionRequests)) {
            return;
        }

        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        for (InvTransactionRequest request : transactionRequests) {
            if (ObjectUtils.isNotEmpty(request)) {
                lotIds.add(request.getLotId());
            }
            if (ObjectUtils.isNotEmpty(request)) {
                itemIds.add(request.getItemId());
            }
        }
        // Xu ly lay du lieu Item
        Map<Long, LotMaster> lotMasterByMap = lotService.findByIds(context, -1L, lotIds).collect(Collectors.toMap(LotMaster::getId, lotMaster -> lotMaster));
        // Xu ly lay du lieu Item
        Map<Long, Item> itemByMap = itemService.findByIds(context, itemIds).collect(Collectors.toMap(Item::getId, item -> item));
        List<InvTransaction> invTransactions = new ArrayList<>();
        transactionRequests.forEach(request -> {
            valid(context, request);

            if (ObjectUtils.isEmpty(request)) {
                String code = generateCode(context, invHeader);
                request.setCode(code);
            }

            if (ObjectUtils.isNotEmpty(request.getLotId())) {
                LotMaster lotMaster = lotMasterByMap.get(request.getLotId());
                if (ObjectUtils.isEmpty(lotMaster)) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.lot_inv_header_not_found);
                }
            }

            Item item = itemByMap.get(request.getItemId());
            if (ObjectUtils.isEmpty(item)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            }

            invTransactions.add(InvTransaction.of(context, request, item));
        });

        if (ObjectUtils.isNotEmpty(invTransactions)) {
            repo.saveAll(invTransactions);
        }

        // Chua co xu ly tai khoan...
    }

    @Transactional
    public InvTransactionResponse update(RequestContext context, Long id, InvTransactionRequest request) {
        InvTransaction invTransaction = findById(context, id);
        valid(context, request);
        // Validate InvHeader exists
        InvHeader invHeader = getInvHeaderService().findById(context, request.getInvHeader());
        Item item = itemService.findById(context, request.getItemId());
        invTransaction.updateFrom(context, request);
        invTransaction = repo.save(invTransaction);

        //todo xử lý loại giao dịch GI,GR
        if (invHeader.getTransaction().equals("GI")) {
            lotService.reserveLotPick(context, LotPickRequest.pickGoodsReceiver(invHeader, invTransaction, item, request.getPickItems()));
        }

        List<InvAccounting> accounts = new ArrayList<>();
        if (request.getAccount() != null) {
            accounts = invAccountingService.createOrUpdateBatch(context, invTransaction, request.getAccount());
        }

        return InvTransactionResponse.of(invTransaction, accounts);
    }


    @Transactional
    public void saveAll(List<InvTransaction> transactions) {
        repo.saveAll(transactions);
    }

    @Transactional
    public InvTransaction disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public InvTransaction changeStatus(RequestContext context, Long id, Integer status) {
        InvTransaction itemTransaction = findById(context, id);
        itemTransaction.changeStatus(context, status);
        return itemTransaction;
    }

    @Transactional
    public InvTransaction enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public InvTransaction findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvTransaction.class, id));
    }


    @Transactional(readOnly = true)
    public InvTransactionResponse getById(RequestContext context, Long id) {
        InvTransaction invTransaction = repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvTransaction.class, id));

        List<InvAccounting> accounts = invAccountingService.findByItemTransaction(context, invTransaction);
        InvHeader header = invHeaderService.findById(context, invTransaction.getInvHeader());
        List<PickItem> transactions = null;
        if (header.getTransaction().equals("GI")) {
            //get pick item if so
            transactions = lotActionRepo.findReservedByItemAndWarehouse(context.getCompanyId(), invTransaction.getItemId(), invTransaction.getToWarehouse());
        }
        return InvTransactionResponse.of(invTransaction, accounts, transactions);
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
    public List<InvTransaction> findByItemId(RequestContext context, Long itemId) {
        return repo.findByCompanyIdAndItemId(context.getCompanyId(), itemId);
    }

    @Transactional(readOnly = true)
    public List<InvTransaction> findByState(RequestContext context, String state) {
        return repo.findByCompanyIdAndState(context.getCompanyId(), state);
    }

    @Transactional(readOnly = true)
    public Page<InvTransaction> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransactionResponse> getAllByInvHeader(RequestContext context, Long invHeader, BasicSearch search, Pageable pageable) {
        return repo.findByCompanyIdAndInvHeader(context.getCompanyId(), invHeader, search.getKeyword(), search.getStatus(), pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransactionResponse> getAllByInvHeaderForView(RequestContext context, Long invHeader, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndInvHeader(context.getCompanyId(), invHeader, keyword, status, pageable);
    }


    @Transactional(readOnly = true)
    public Page<InvTransaction> getAllByItemId(RequestContext context, Long itemId, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndItemId(context.getCompanyId(), itemId, keyword, status, pageable);
    }

    private InvHeaderService getInvHeaderService() {
        return StaticContextAccessor.getBean(InvHeaderService.class);
    }
}
