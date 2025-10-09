package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.InvTransactionPoRequest;
import com.xdp.inv.dto.request.InvTransactionRequest;
import com.xdp.inv.dto.request.InvTransactionSoRequest;
import com.xdp.inv.dto.response.*;
import com.xdp.inv.dto.search.BasicSearch;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_po.sdk.api.SharedPoTransactionAPI;
import com.xdp.scm_po.sdk.dto.PoTransactionDTO;
import com.xdp.scm_po.sdk.dto.request.PoRequest;
import com.xdp.scm_po.sdk.dto.response.PoResponse;
import com.xdp.scm_so.sdk.api.SharedSoTransactionAPI;
import com.xdp.scm_so.sdk.dto.SoTransactionDTO;
import com.xdp.scm_so.sdk.dto.request.SoRequest;
import com.xdp.scm_so.sdk.dto.response.SoResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
public class InvTransactionService {

    @Autowired
    private SharedPoTransactionAPI sharedPoTransactionAPI;

    @Autowired
    private SharedSoTransactionAPI sharedSoTransactionAPI;

    @Autowired
    private InvTransactionRepo repo;

    @Autowired
    private InvHeaderRepo invHeaderRepo;

    @Autowired
    private LotTransactionRepo lotTransactionRepo;

    @Autowired
    private InvAccountingRepo invAccountingRepo;

    @Autowired
    private ItemWarehouseRepo itemWarehouseRepo;

    @Autowired
    private ItemWarehouseHistoryRepo itemWarehouseHistoryRepo;

    @Autowired
    private ItemSiteRepo itemSiteRepo;

    @Autowired
    private LotMasterRepo lotMasterRepo;

    @Autowired
    private LotHistoryRepo lotHistoryRepo;

    @Autowired
    private LotService lotService;

    @Autowired
    private GoodsIssueService goodsIssueService;

    @Autowired
    private WarehouseService warehouseService;

    // @Autowired
    // private CodeGeneratorService codeGeneratorService;

    @Autowired
    private InvAccountingService invAccountingService;

    @Autowired
    private ItemExchangeService itemExchangeService;

    @Autowired
    private SupportService supportService;

    @Autowired
    private ItemWarehouseService itemWarehouseService;

    private InvHeaderService getInvHeaderService() {
        return StaticContextAccessor.getBean(InvHeaderService.class);
    }

    private ItemService getItemService() {
        return StaticContextAccessor.getBean(ItemService.class);
    }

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
        Map<Long, ItemSuggestResponse> activeExistItems = getItemService().getIdActiveByIds(context, idsMapping.keySet());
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
            return supportService.generateCode(
                    context,
                    ApplicationConstants.EntityType.inv_transaction,
                    Map.of("INV_HEADER", request.getCode())
            );
            // return codeGeneratorService.generateCode(context, "Transaction", null, Map.of("header", request.getCode()));
        } catch (Exception e) {
            log.error("Failed to generate item code for: {}", request.getCode(), e);
            throw new RuntimeException("Failed to generate item code: " + e.getMessage(), e);
        }
    }

    @Transactional
    public InvTransactionResponse create(RequestContext context, InvTransactionRequest request) {
        valid(context, request);
        // Validate InvHeader exists
        InvHeader invHeader = getInvHeaderService().findById(context, request.getInvHeader());

        if (request.getCode() == null) {
            String code = generateCode(context, invHeader);
            request.setCode(code);
        }
        // Validate Item exists
        Item item = getItemService().findById(context, request.getItemId());
        InvTransaction invTransaction = repo.save(InvTransaction.of(context, request, item));
        // Xử lý loại giao dịch GI (Goods Issue)
        if (ApplicationConstants.TransactionType.GI.name().equalsIgnoreCase(invHeader.getTransaction())) {
            goodsIssueService.processGoodsIssue(context, item, invTransaction);
        }

        // Cap nhap tong so von hoa
        Double totalAmount = repo.sumTotalAmount(context.getCompanyId(), invHeader.getId(), -1L);
        Double newTranTotalAmount = Optional.of(invTransaction.getTotalAmount().doubleValue()).orElse(0.0);
        invHeader.setTotalAmount(totalAmount + newTranTotalAmount);
        invHeaderRepo.save(invHeader);

        List<InvAccounting> accounts = null;
        if (request.getAccount() != null) {
            accounts = invAccountingService.createOrUpdateBatch(context, invTransaction, request.getAccount());
        }
        return InvTransactionResponse.of(invTransaction, item, accounts);
    }

    @Transactional
    public InvTransactionResponse update(RequestContext context, Long id, InvTransactionRequest request) {
        InvTransaction invTransaction = findById(context, id);

        valid(context, request);
        // Validate InvHeader exists
        InvHeader invHeader = getInvHeaderService().findById(context, request.getInvHeader());
        Item item = getItemService().findById(context, request.getItemId());
        invTransaction.updateFrom(context, request);
        invTransaction = repo.save(invTransaction);
        // Xử lý loại giao dịch GI (Goods Issue)
        if (ApplicationConstants.TransactionType.GI.name().equalsIgnoreCase(invHeader.getTransaction())) {
            goodsIssueService.processGoodsIssue(context, item, invTransaction);
        }

        // Cap nhap tong so von hoa
        Double totalAmount = repo.sumTotalAmount(context.getCompanyId(), invHeader.getId(), invTransaction.getId());
        Double newTranTotalAmount = Optional.of(request.getTotalAmount().doubleValue()).orElse(0.0);
        invHeader.setTotalAmount(totalAmount + newTranTotalAmount);
        invHeaderRepo.save(invHeader);

        List<InvAccounting> accounts = new ArrayList<>();
        if (request.getAccount() != null) {
            accounts = invAccountingService.createOrUpdateBatch(context, invTransaction, request.getAccount());
        }

        return InvTransactionResponse.of(invTransaction, item, accounts);
    }

    /**
     * Luu danh sach Inv Transaction Nhap kho tu nguon PO
     */
    @Transactional
    public void processSaveByPO(RequestContext context, Long invHeaderId, List<InvTransactionPoRequest> requests) {
        if (ObjectUtils.isEmpty(requests)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        InvHeader invHeader = invHeaderRepo
                .findByCompanyIdAndId(context.getCompanyId(), invHeaderId)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, invHeaderId));

        Map<Long, InvTransaction> existTransactionByMap =
                repo.findByCompanyIdAndInvHeader(context.getCompanyId(), invHeaderId)
                        .filter(item -> ObjectUtils.isNotEmpty(item.getRefId()))
                        .collect(Collectors.toMap(InvTransaction::getRefId, item -> item));

        // Chi cho phep thao tac voi Tao moi
        if (!Objects.equals(invHeader.getStatus(), ApplicationConstants.STATUS_NEW)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }

        Map<Long, InvTransactionPoRequest> poHeaderRequestByMap = new HashMap<>();
        Map<Long, InvTransactionPoRequest> poTransactionRequestByMap = new HashMap<>();

        requests.forEach(request -> {
            if (ObjectUtils.isEmpty(request.getId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_blank_id);
            }
            if (ObjectUtils.isEmpty(request.getType())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_blank_type);
            }

            if ("HEADER".equalsIgnoreCase(request.getType())) {
                poHeaderRequestByMap.put(request.getId(), request);
            } else if ("ITEM".equalsIgnoreCase(request.getType())) {
                poTransactionRequestByMap.put(request.getId(), request);
            }
        });

        PoRequest poRequest = PoRequest
                .builder()
                .headerIds(poHeaderRequestByMap.keySet())
                .transactionIds(poTransactionRequestByMap.keySet())
                .build();
        PoResponse poResponse = sharedPoTransactionAPI.getListBy(context.getCompanyId(), context.getRequester(), poRequest);

        List<PoTransactionDTO> allDTOs = new ArrayList<>();
        if (ObjectUtils.isNotEmpty(poResponse.getListByHeaderIds())) {
            allDTOs.addAll(poResponse.getListByHeaderIds());
        }
        if (ObjectUtils.isNotEmpty(poResponse.getListByTransactionIds())) {
            allDTOs.addAll(poResponse.getListByTransactionIds());
        }

        Set<Long> itemIds = allDTOs.stream()
                .map(PoTransactionDTO::getItemId)
                .collect(Collectors.toSet());

        // Lay thong tin Item
        Map<Long, Item> itemByMap = getItemService().findByIds(context, itemIds)
                .collect(Collectors.toMap(Item::getId, i -> i));

        // Xu ly lay ra nhung thang chua co de them moi
        for (PoTransactionDTO dto : allDTOs) {
            InvTransactionPoRequest req = poHeaderRequestByMap.getOrDefault(dto.getPoHeaderId(),
                    poTransactionRequestByMap.getOrDefault(dto.getId(), new InvTransactionPoRequest()));

            BigDecimal quantity = BigDecimal.valueOf(ObjectUtils.isNotEmpty(req.getQuantity()) ? req.getQuantity() : dto.getQuantity());
            BigDecimal unitCost = ObjectUtils.isNotEmpty(req.getUnitCost()) ? BigDecimal.valueOf(req.getUnitCost()) : dto.getUnitCost();
            BigDecimal totalAmount = quantity.multiply(unitCost);

            InvTransaction invTransaction = existTransactionByMap.get(dto.getId());
            if (ObjectUtils.isEmpty(invTransaction)) {
                Item item = itemByMap.get(dto.getItemId());
                String itemCode = Optional.of(item.getCode()).orElse(null);
                String code = generateCode(context, invHeader);

                invTransaction = buildInvTransaction(
                        context, invHeader, dto, itemCode,
                        quantity, unitCost, totalAmount, code
                );

                // Validate transaction
                validate(invTransaction);
            } else {
                invTransaction.setQuantity(quantity.doubleValue());
                invTransaction.setUnitCost(unitCost.doubleValue());
                invTransaction.setTotalAmount(totalAmount);
            }

            existTransactionByMap.put(dto.getId(), invTransaction);
        }

        // Tinh tong
        BigDecimal invTotalAmount = getTotalAmount(existTransactionByMap.values().stream().toList());
        invHeader.setTotalAmount(invTotalAmount.doubleValue());

        // Save
        invHeaderRepo.save(invHeader);
        repo.saveAll(existTransactionByMap.values());
    }

    /**
     * Luu danh sach Inv Transaction Xuat kho ban hang tu nguon SO
     */
    @Transactional
    public void processSaveBySO(RequestContext context, Long invHeaderId, List<InvTransactionSoRequest> requests) {
        if (ObjectUtils.isEmpty(requests)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        InvHeader invHeader = invHeaderRepo
                .findByCompanyIdAndId(context.getCompanyId(), invHeaderId)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, invHeaderId));

        Map<Long, InvTransaction> existTransactionByMap = new HashMap<>();
        Set<Long> invTransactionIds = new HashSet<>();

        for (InvTransaction invTransaction : repo.findByCompanyIdAndInvHeader(context.getCompanyId(), invHeaderId).toList()) {
            Long refId = invTransaction.getRefId();
            Long id = invTransaction.getId();
            if (ObjectUtils.isNotEmpty(refId)) {
                existTransactionByMap.put(refId, invTransaction);
            }
            if (ObjectUtils.isNotEmpty(id)) {
                invTransactionIds.add(id);
            }
        }

        // Chi cho phep thao tac voi Tao moi
        if (!Objects.equals(invHeader.getStatus(), ApplicationConstants.STATUS_NEW)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }

        Map<Long, InvTransactionSoRequest> soHeaderRequestByMap = new HashMap<>();
        Map<Long, InvTransactionSoRequest> soTransactionRequestByMap = new HashMap<>();

        requests.forEach(request -> {
            if (ObjectUtils.isEmpty(request.getId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_blank_id);
            }
            if (ObjectUtils.isEmpty(request.getType())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_blank_type);
            }

            if ("HEADER".equalsIgnoreCase(request.getType())) {
                soHeaderRequestByMap.put(request.getId(), request);
            } else if ("ITEM".equalsIgnoreCase(request.getType())) {
                soTransactionRequestByMap.put(request.getId(), request);
            }
        });

        SoRequest soRequest = SoRequest
                .builder()
                .headerIds(soHeaderRequestByMap.keySet())
                .transactionIds(soTransactionRequestByMap.keySet())
                .build();
        SoResponse soResponse = sharedSoTransactionAPI.getListBy(context.getCompanyId(), context.getRequester(), soRequest);

        List<SoTransactionDTO> allDTOs = Stream.of(
                        soResponse.getListByHeaderIds(),
                        soResponse.getListByTransactionIds()
                )
                .filter(CollectionUtils::isNotEmpty)
                .flatMap(Collection::stream)
                .toList();

        List<ItemWarehouseHistory> itemWarehouseHistories = new ArrayList<>();
        List<LotHistory> lotHistories = new ArrayList<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> deleteLotByTranIds = new HashSet<>();

        for (SoTransactionDTO dto : allDTOs) {
            if (ObjectUtils.isNotEmpty(dto.getSiteId())) siteIds.add(dto.getSiteId());
            if (ObjectUtils.isNotEmpty(dto.getWarehouseId())) warehouseIds.add(dto.getWarehouseId());
            if (ObjectUtils.isNotEmpty(dto.getItemId())) itemIds.add(dto.getItemId());
        }

        // Lay thong tin Item
        Map<Long, ItemResponse> itemResponseByMap = getItemService().findItemAndExchangeByIds(context, itemIds)
                .collect(Collectors.toMap(ItemResponse::getId, i -> i));

        // Map du lieu voi Item Warehouse
        Map<String, ItemWareHouse> itemWarehouseByMap = itemWarehouseRepo
                .getItemWareHouseBy(context.getCompanyId(), siteIds, warehouseIds, itemIds)
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));

        // Map du lieu voi Item Site
        Map<String, ItemSite> itemSiteByMap = itemSiteRepo
                .getItemSitesBy(context.getCompanyId(), siteIds, itemIds)
                .collect(Collectors.toMap(
                        is -> StringUtils.buildMultiKey(is.getUnit(), is.getItemId(), is.getSiteId()),
                        is -> is
                ));

        // Lay thong tin Lot (Mac dinh la FIFO)
        List<LotMaster> lotMasters = lotMasterRepo.findDataBy(context.getCompanyId(), itemIds, siteIds, warehouseIds).toList();

        // Lay thong tin So kha dung cua Lot dang Pick
        Map<Long, Double> lotAvailableByMap = lotTransactionRepo.getPickByTransactionsRaw(context.getCompanyId(), invTransactionIds)
                .stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (Double) row[1]
                ));

        // Xu ly lay ra nhung thang chua co de them moi
        for (SoTransactionDTO dto : allDTOs) {
            InvTransactionSoRequest req = soHeaderRequestByMap.getOrDefault(dto.getSoHeaderId(),
                    soTransactionRequestByMap.getOrDefault(dto.getId(), new InvTransactionSoRequest()));

            double oldQuantity = 0D;
            BigDecimal quantity = BigDecimal.valueOf(ObjectUtils.isNotEmpty(req.getQuantity()) ? req.getQuantity() : dto.getQuantity());
            BigDecimal unitCost = ObjectUtils.isNotEmpty(req.getUnitCost()) ? BigDecimal.valueOf(req.getUnitCost()) : dto.getUnitCost();
            BigDecimal totalAmount = quantity.multiply(unitCost);

            InvTransaction invTransaction = existTransactionByMap.get(dto.getId());
            ItemResponse itemResponse = itemResponseByMap.get(dto.getItemId());

            if (ObjectUtils.isEmpty(itemResponse)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            }

            if (ObjectUtils.isEmpty(invTransaction)) {
                String code = generateCode(context, invHeader);

                invTransaction = buildInvTransaction(
                        context, invHeader, dto, itemResponse.getCode(),
                        quantity, unitCost, totalAmount, code
                );

                // Validate transaction
                validate(invTransaction);
            } else {
                if (quantity.doubleValue() == invTransaction.getQuantity()
                        && unitCost.doubleValue() != invTransaction.getUnitCost()) {
                    continue;
                }
                oldQuantity = invTransaction.getQuantity();
                invTransaction.setQuantity(quantity.doubleValue());
                invTransaction.setUnitCost(unitCost.doubleValue());
                invTransaction.setTotalAmount(totalAmount);

                // Xoa du lieu Lot Transaction cu neu co
                deleteLotByTranIds.add(invTransaction.getId());
            }

            // Cap nhap du lieu giao dich
            existTransactionByMap.put(dto.getId(), invTransaction);

            Double baseQuantity = quantity.doubleValue();
            String baseUnit = dto.getUnit();
            if (ObjectUtils.isNotEmpty(dto.getUnit())
                    && ObjectUtils.isNotEmpty(itemResponse.getUnit())
                    && !Objects.equals(dto.getUnit(), itemResponse.getUnit())
            ) {
                baseQuantity = itemExchangeService.convertQuantity(context, dto.getItemId(), dto.getUnit(), itemResponse.getUnit(), dto.getQuantity());
                baseUnit = itemResponse.getUnit();

                if (ObjectUtils.isEmpty(baseQuantity) || baseQuantity <= 0) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid,
                            "Failed to convert quantity to base unit");
                }
            }

            // Cap nhap so luong kho
            itemWarehouseService.updateWarehouseQuantity(
                    context, itemWarehouseByMap, baseUnit,
                    dto.getItemId(), dto.getSiteId(), dto.getWarehouseId(),
                    baseQuantity, oldQuantity,
                    itemWarehouseHistories
            );

            // Cap nhap so luong Lot
            lotService.processUpdateLot(
                    context, dto, itemResponse.getPricingMethod(),
                    baseQuantity, invHeader, invTransaction, lotMasters,
                    lotHistories, lotTransactions, lotAvailableByMap, itemSiteByMap
            );
        }

        // Tinh tong
        BigDecimal invTotalAmount = getTotalAmount(existTransactionByMap.values().stream().toList());
        invHeader.setTotalAmount(invTotalAmount.doubleValue());

        // Xoa du lieu Lot Transactionn neu co (Danh cho xuat kho)
        if (ObjectUtils.isNotEmpty(deleteLotByTranIds)) {
            lotTransactionRepo.deleteByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), deleteLotByTranIds);
        }

        // Save InvHeader
        invHeaderRepo.save(invHeader);
        // Save List Lot Master
        lotMasterRepo.saveAll(lotMasters);
        // Save List Lot History
        if (ObjectUtils.isNotEmpty(lotHistories)) {
            lotHistoryRepo.saveAll(lotHistories);
        }
        // Save List Lot Transaction
        if (ObjectUtils.isNotEmpty(lotTransactions)) {
            lotTransactionRepo.saveAll(lotTransactions);
        }
        // Save List Item Warehouse
        itemWarehouseRepo.saveAll(itemWarehouseByMap.values());
        // Save List Item Warehouse History
        if (ObjectUtils.isNotEmpty(itemWarehouseHistories)) {
            itemWarehouseHistoryRepo.saveAll(itemWarehouseHistories);
        }
        // Save List Inv Transaction
        repo.saveAll(existTransactionByMap.values());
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
        Map<Long, Item> itemByMap = getItemService().findByIds(context, itemIds).collect(Collectors.toMap(Item::getId, item -> item));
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
    }

    /**
     * Tao danh sach Item Transaction tu nguon PO
     */
    @Transactional
    public void createList(RequestContext context, InvHeader invHeader) {
        if (ObjectUtils.isEmpty(invHeader)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_inv_header_required);
        }
        if (ObjectUtils.isEmpty(invHeader.getRefCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_ref_code);
        }

        List<PoTransactionDTO> poTransactionDTOs = sharedPoTransactionAPI.getByPoHeaderCode(context.getCompanyId(), context.getRequester(), invHeader.getRefCode());
        if (ObjectUtils.isEmpty(poTransactionDTOs)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_not_found_transaction);
        }

        Set<Long> itemIds = poTransactionDTOs.stream().map(PoTransactionDTO::getItemId).collect(Collectors.toSet());
        Map<Long, Item> itemByMap = getItemService().findByIds(context, itemIds).collect(Collectors.toMap(Item::getId, item -> item));

        BigDecimal invTotalAmount = BigDecimal.ZERO;
        List<InvTransaction> invTransactions = new ArrayList<>();

        for (PoTransactionDTO dto : poTransactionDTOs) {
            Item item = itemByMap.getOrDefault(dto.getItemId(), new Item());

            BigDecimal quantity = BigDecimal.valueOf(dto.getQuantity() == null ? 0.0 : dto.getQuantity());
            BigDecimal unitCost = dto.getUnitCost() == null ? BigDecimal.ZERO : dto.getUnitCost();
            BigDecimal totalAmount = quantity.multiply(unitCost);

            invTotalAmount = invTotalAmount.add(totalAmount);

            // Tao code
            String code = generateCode(context, invHeader);

            InvTransaction invTransaction = buildInvTransaction(
                    context, invHeader, dto, item.getCode(),
                    quantity, unitCost, totalAmount, code
            );

            // Validate transaction
            validate(invTransaction);

            invTransactions.add(invTransaction);
        }

        invHeader.setTotalAmount(invTotalAmount.doubleValue());
        repo.saveAll(invTransactions);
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
        InvHeader header = getInvHeaderService().findById(context, invTransaction.getInvHeader());
        List<PickItem> transactions = null;
        if (header.getTransaction().equals("GI")) {
            //get pick item if so
            transactions = lotTransactionRepo.findReservedByItemAndWarehouse(context.getCompanyId(), invTransaction.getId(), invTransaction.getItemId(), invTransaction.getFromWarehouse());
        }

        return InvTransactionResponse.of(invTransaction, accounts, transactions);
    }

    @Transactional
    public void deleteBy(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        Set<Long> invHeaderIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> deleteLotByTranIds = new HashSet<>();
        Set<Long> deleteAccByTranIds = new HashSet<>();
        boolean updateItemWarehouse = false;

        List<InvTransactionDTO> existDTOs = repo.getInvTransactionDTOsBy(context.getCompanyId(), ids).toList();

        if (ObjectUtils.isEmpty(existDTOs)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data_delete);
        }

        existDTOs.forEach(dto -> {
            // Chi cho phep thao tac voi Tao moi
            if (!Objects.equals(ApplicationConstants.STATUS_NEW, dto.getHeaderStatus())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
            }
            Optional.ofNullable(dto.getInvHeader()).ifPresent(invHeaderIds::add);
            Optional.ofNullable(dto.getFromSite()).ifPresent(siteIds::add);
            Optional.ofNullable(dto.getFromWarehouse()).ifPresent(warehouseIds::add);
            Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
        });

        // Map du lieu voi Phieu
        Map<Long, InvHeader> invHeaderByMap = invHeaderRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), invHeaderIds)
                .collect(Collectors.toMap(
                        InvHeader::getId,
                        item -> item
                ));

        // Map du lieu voi Kho
        Map<String, ItemWareHouse> itemWarehouseByMap = itemWarehouseRepo
                .getItemWareHouseBy(context.getCompanyId(), siteIds, warehouseIds, itemIds)
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));

        // Xu ly khoi phuc so luong ton kho Khi xoa du lieu Xuat
        for (InvTransactionDTO dto : existDTOs) {
            if (Objects.equals(ApplicationConstants.TransactionType.GI.name(), dto.getTransaction())) {
                if (!Objects.equals(dto.getUnit(), dto.getUnitBase())) {
                    Double baseQuantity = itemExchangeService.convertQuantity(context, dto.getItemId(), dto.getUnit(), dto.getUnitBase(), dto.getQuantity());
                    dto.setUnit(dto.getUnitBase());
                    dto.setQuantity(baseQuantity);
                }
                String itemWarehouseKey = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getFromSite(), dto.getFromWarehouse());
                ItemWareHouse itemWarehouse = itemWarehouseByMap.get(itemWarehouseKey);
                if (ObjectUtils.isEmpty(itemWarehouse)) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.item_warehouse_validate_not_found);
                }

                // Khoi phuc lai so luong ton kho
                itemWarehouse.setAllocated(itemWarehouse.getAllocated() - dto.getQuantity());
                itemWarehouse.setOnHand(itemWarehouse.getOnHand() - dto.getQuantity());
                itemWarehouse.setAvailable(itemWarehouse.getOnHand() - itemWarehouse.getAllocated() + dto.getQuantity());

                // Cap nhat lai du lieu
                itemWarehouseByMap.put(itemWarehouseKey, itemWarehouse);
                updateItemWarehouse = true;

                // Xu ly xoa Lot neu co (Danh cho xuat kho)
                deleteLotByTranIds.add(dto.getId());
            }
            // Xu ly xoa Lot neu co (Danh cho nhap kho)
            else if (Objects.equals(ApplicationConstants.TransactionType.GR.name(), dto.getTransaction())) {
                deleteAccByTranIds.add(dto.getId());
            }

            // Xu ly hoan lai so tien Tong von hoa
            InvHeader invHeader = invHeaderByMap.get(dto.getInvHeader());
            Double invTotalAmount = Optional.ofNullable(invHeader.getTotalAmount()).orElse(0.0);
            Double tranOldTotal = Optional.of(dto.getTotalAmount().doubleValue()).orElse(0.0);
            invHeader.setTotalAmount(invTotalAmount - tranOldTotal);
            invHeaderByMap.put(invHeader.getId(), invHeader);
        }

        // Luu du lieu kho
        if (updateItemWarehouse && !itemWarehouseByMap.isEmpty()) {
            itemWarehouseRepo.saveAll(itemWarehouseByMap.values());
        }

        // Xoa du lieu Lot Transactionn neu co (Danh cho xuat kho)
        if (ObjectUtils.isNotEmpty(deleteLotByTranIds)) {
            lotTransactionRepo.deleteByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), deleteLotByTranIds);
        }

        // Xoa du lieu Inv Accounting neu co (Danh cho Nhap kho)
        if (ObjectUtils.isNotEmpty(deleteAccByTranIds)) {
            invAccountingRepo.deleteByCompanyIdAndItemTransactionIdIn(context.getCompanyId(), deleteAccByTranIds);
        }

        // Cap nhat lai tong so von hoa
        if (!invHeaderByMap.isEmpty()) {
            invHeaderRepo.saveAll(invHeaderByMap.values());
        }

        // Xoa du lieu Transaction
        repo.deleteByCompanyIdAndIdIn(context.getCompanyId(), ids);
    }

    @Transactional(readOnly = true)
    public List<ItemTransactionResponse> findByInvHeader(RequestContext context, Long invHeader) {
        return repo.getByInvHeader(context.getCompanyId(), invHeader).toList();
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

    private void validate(InvTransaction invTransaction) {
        if (ObjectUtils.isEmpty(invTransaction.getInvHeader())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_inv_header_id);
        }
        if (ObjectUtils.isEmpty(invTransaction.getItemId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_item_id);
        }
        if (ObjectUtils.isEmpty(invTransaction.getFromWarehouse())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_warehouse_id);
        }
        if (ObjectUtils.isEmpty(invTransaction.getFromSite())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_required_site_id);
        }
    }

    private InvTransaction buildInvTransaction(
            RequestContext context,
            InvHeader invHeader,
            PoTransactionDTO dto,
            String itemCode,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalAmount,
            String code
    ) {
        return InvTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeader(invHeader.getId())
                .code(code)
                .itemId(dto.getItemId())
                .itemCode(itemCode)
                .refId(dto.getId())
                .refCode(dto.getPoHeaderCode())
                .unit(dto.getUnit())
                .fromWarehouse(dto.getWarehouseId())
                .fromSite(dto.getSiteId())
                .quantity(quantity.doubleValue())
                .unitCost(unitCost.doubleValue())
                .totalAmount(totalAmount)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(dto.getStatus())
                .version(0L)
                .isNew(true)
                .build();
    }

    private InvTransaction buildInvTransaction(
            RequestContext context,
            InvHeader invHeader,
            SoTransactionDTO dto,
            String itemCode,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalAmount,
            String code
    ) {
        return InvTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeader(invHeader.getId())
                .code(code)
                .itemId(dto.getItemId())
                .itemCode(itemCode)
                .refId(dto.getId())
                .refCode(dto.getSoHeaderCode())
                .unit(dto.getUnit())
                .fromWarehouse(dto.getWarehouseId())
                .fromSite(dto.getSiteId())
                .quantity(quantity.doubleValue())
                .unitCost(unitCost.doubleValue())
                .totalAmount(totalAmount)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(dto.getStatus())
                .version(0L)
                .isNew(true)
                .build();
    }

    private BigDecimal getTotalAmount(List<InvTransaction> invTransactions) {
        BigDecimal invTotalAmount = BigDecimal.ZERO;
        for (InvTransaction item : invTransactions) {
            if (ObjectUtils.isNotEmpty(item.getTotalAmount())) {
                invTotalAmount = invTotalAmount.add(item.getTotalAmount());
            }
        }
        return invTotalAmount;
    }

    private static Comparator<LotMaster> getComparatorBy(String pricingMethod) {
        if (ApplicationConstants.PricingMethod.FEFO.name().equalsIgnoreCase(pricingMethod)) {
            return Comparator.comparing(
                    LotMaster::getExpiredDate,
                    Comparator.nullsLast(Comparator.naturalOrder())
            );
        }
        return (a, b) -> 0; // comparator "noop" - khong thay doi thu tu
    }


}
