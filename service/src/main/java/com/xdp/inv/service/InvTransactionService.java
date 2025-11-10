package com.xdp.inv.service;

import com.xdp.inv.cache.ItemCacheService;
import com.xdp.inv.dto.request.InvTransactionDoRequest;
import com.xdp.inv.dto.request.InvTransactionGrRequest;
import com.xdp.inv.dto.request.InvTransactionRequest;
import com.xdp.inv.dto.response.*;
import com.xdp.inv.dto.search.BasicSearch;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_po.sdk.dto.request.GrRequest;
import com.xdp.scm_po.sdk.dto.response.GrResponse;
import com.xdp.scm_so.sdk.api.SharedDoTransactionAPI;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import com.xdp.scm_so.sdk.dto.request.DoRequest;
import com.xdp.scm_so.sdk.dto.response.DoResponse;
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
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.inv.utils.ApplicationConstants.*;
import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Service
@Slf4j
public class InvTransactionService {

    @Autowired
    private SharedGrTransactionAPI sharedGrTransactionAPI;

    @Autowired
    private SharedDoTransactionAPI sharedDoTransactionAPI;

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
    private SiteService siteService;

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
    @Autowired
    private InvHeaderService invHeaderService;
    @Autowired
    private InvTransactionRepo invTransactionRepo;

    @Autowired
    private ItemCacheService itemCacheService;

    private InvHeaderService getInvHeaderService() {
        return StaticContextAccessor.getBean(InvHeaderService.class);
    }

    private ItemService getItemService() {
        return StaticContextAccessor.getBean(ItemService.class);
    }

    private void valid(RequestContext context, InvTransactionDTO dto) {
        if (dto.getInvHeaderId() == null) {
            throw new BusinessException(ValidationCode.item_transaction_inv_header_required);
        }
        if (dto.getItemId() == null) {
            throw new BusinessException(ValidationCode.item_transaction_item_id_required);
        }
        if (dto.getQuantity() == null || dto.getQuantity() <= 0) {
            throw new BusinessException(ValidationCode.item_transaction_quantity_required);
        }
        if (StringUtils.isEmpty(dto.getUnit())) {
            throw new BusinessException(ValidationCode.item_transaction_unit_required);
        }
    }

    @Transactional
    public Map<Long, Object> validBatch(RequestContext context, List<InvTransactionDTO> DTOs) {
        if (ObjectUtils.isEmpty(DTOs)) {
            throw new BusinessException(ValidationCode.item_transaction_list_empty);
        }
        Map<Long, Object> errors = new ConcurrentHashMap<>();
        Map<Long, InvTransactionDTO> idsMapping = new ConcurrentHashMap<>();
        Set<Long> warehouseIds = new HashSet<>();
        DTOs.forEach(dto -> {
            idsMapping.put(dto.getItemId(), dto);
            warehouseIds.add(dto.getWarehouseId());
            // warehouseIds.add(request.getToWarehouse());
        });
        Map<Long, WarehouseSiteResponse> warehouses = warehouseService.getWareHouseActive(context, warehouseIds);
        Map<Long, ItemSuggestResponse> activeExistItems = getItemService().getIdActiveByIds(context, idsMapping.keySet());
        DTOs.forEach(dto -> {
            Map<String, Object> error = valid(dto, activeExistItems.keySet(), warehouses);
            if (error != null && !error.isEmpty()) {
                errors.put(dto.getId(), error);
            }
            dto.setItemCode(activeExistItems.get(dto.getItemId()).getCode());
        });
        return errors;
    }

    public Map<String, Object> valid(InvTransactionDTO dto, Set<Long> items, Map<Long, WarehouseSiteResponse> warehouses) {
        Map<String, Object> error = new ConcurrentHashMap<>();
        if (dto.getItemId() == null) {
            error.put("itemId", MessageContext.getMessage(ValidationCode.item_transaction_item_id_required.getMsg()));
        }
        if (dto.getQuantity() == null || dto.getQuantity() <= 0) {
            error.put("quantity", MessageContext.getMessage(ValidationCode.item_transaction_quantity_required.getMsg()));
        }
        if (StringUtils.isEmpty(dto.getUnit())) {
            error.put("unit", MessageContext.getMessage(ValidationCode.item_transaction_unit_required.getMsg()));
        }
        if (dto.getUnitCost() == null || dto.getUnitCost() < 0) {
            error.put("unitCost", MessageContext.getMessage(ValidationCode.item_transaction_unit_cost_required.getMsg()));
        }
        if (!items.contains(dto.getItemId())) {
            error.put("itemId", MessageContext.getMessage(ValidationCode.item_not_found_or_inactive.getMsg()));
        }
        error.putAll(validWareHouse("warehouseId", dto.getWarehouseId(), dto.getSiteId(), warehouses));
        // error.putAll(validWareHouse("toWarehouse", request.getToWarehouse(), request.getToSite(), warehouses));
        return error;
    }

    public Map<String, Object> validWareHouse(String errorCode, Long warehouseId, Long siteId, Map<Long, WarehouseSiteResponse> warehouses) {
        Map<String, Object> error = new ConcurrentHashMap<>();
        if (warehouseId != null && siteId != null) {
            if (!warehouses.containsKey(warehouseId)) {
                error.put(errorCode, MessageContext.getMessage(ValidationCode.warehouse_not_found_or_inactive.getMsg()));
            } else {
                if (!siteId.equals(warehouses.get(warehouseId).getSiteId())) {
                    error.put(errorCode, MessageContext.getMessage(ValidationCode.warehouse_not_in_site.getMsg()));
                }
            }
        }
        return error;
    }

    @Transactional
    public List<InvTransaction> createBatch(RequestContext context, InvHeader invHeader, boolean update, List<InvTransactionDTO> DTOs) {
        try {
            List<InvTransaction> itemTransactions = new ArrayList<>();
            Map<String, InvTransactionDTO> mapCodes = DTOs.stream().filter(item -> item.getCode() != null).collect(Collectors.toMap(InvTransactionDTO::getCode, item -> item));
            invTransactionRepo.getByCodes(context.getCompanyId(), mapCodes.keySet()).forEach(item -> {
                InvTransactionDTO dto = mapCodes.get(item.getCode());
                item.update(context, dto);
                itemTransactions.add(item);
                DTOs.remove(dto);
            });
            DTOs.forEach(dto -> {
                itemTransactions.add(createItemTransaction(context, invHeader, dto));
            });

            return itemTransactions;
        } catch (Exception ex) {
            throw new BusinessException(ValidationCode.import_error);
        }
    }

    public InvTransaction createItemTransaction(RequestContext context, InvHeader invHeader, InvTransactionDTO dto) {
        if (dto.getCode() == null) {
            String code = generateCode(context, invHeader);
            dto.setCode(code);
        }
        dto.setInvHeaderId(invHeader.getId());
        return InvTransaction.of(context, dto);
    }

    @Transactional
    public InvTransactionResponse create(RequestContext context, InvTransactionDTO dto) {
        // Validate InvHeader exists
        valid(context, dto);

        InvHeader invHeader = getInvHeaderService().findById(context, dto.getInvHeaderId());

        // Tong tien truoc khi them moi
        Double totalAmount = invTransactionRepo.sumTotalAmount(context.getCompanyId(), invHeader.getId(), -1L);

        if (dto.getCode() == null) {
            String code = generateCode(context, invHeader);
            dto.setCode(code);
        }
        // Validate Item exists
        Item item = getItemService().findById(context, dto.getItemId());
        InvTransaction invTransaction = invTransactionRepo.save(InvTransaction.of(context, dto, item));

        // Xử lý loại giao dịch GI (Goods Issue)
        if (TransactionType.GI.name().equalsIgnoreCase(invHeader.getTransaction())) {
            goodsIssueService.processGoodsIssue(context, item, invTransaction);
        }

        // Cap nhap tong so von hoa
        Double newTranTotalAmount = Optional.of(invTransaction.getTotalAmount().doubleValue()).orElse(0.0);
        invHeader.setTotalAmount(totalAmount + newTranTotalAmount);
        invHeaderRepo.save(invHeader);

        List<InvAccounting> accounts = null;
        if (ObjectUtils.isNotEmpty(dto.getInvAccountingDTOs())) {
            accounts = invAccountingService.createOrUpdateBatch(context, invTransaction, dto.getInvAccountingDTOs());
        }
        return InvTransactionResponse.of(invTransaction, item, accounts);
    }

    @Transactional
    public InvTransactionResponse update(RequestContext context, Long id, InvTransactionDTO dto) {
        InvTransaction invTransaction = findById(context, id);

        // Validate InvHeader exists
        valid(context, dto);

        InvHeader invHeader = getInvHeaderService().findById(context, dto.getInvHeaderId());
        Item item = getItemService().findById(context, dto.getItemId());
        invTransaction.update(context, dto);
        invTransaction = invTransactionRepo.save(invTransaction);

        // Xử lý loại giao dịch GI (Goods Issue)
        if (TransactionType.GI.name().equalsIgnoreCase(invHeader.getTransaction())) {
            goodsIssueService.processGoodsIssue(context, item, invTransaction);
        }

        // Cap nhap tong so von hoa
        Double totalAmount = invTransactionRepo.sumTotalAmount(context.getCompanyId(), invHeader.getId(), invTransaction.getId());
        Double newTranTotalAmount = Optional.of(dto.getTotalAmount().doubleValue()).orElse(0.0);
        invHeader.setTotalAmount(totalAmount + newTranTotalAmount);
        invHeaderRepo.save(invHeader);

        List<InvAccounting> accounts = new ArrayList<>();
        if (ObjectUtils.isNotEmpty(dto.getInvAccountingDTOs())) {
            accounts = invAccountingService.createOrUpdateBatch(context, invTransaction, dto.getInvAccountingDTOs());
        }

        return InvTransactionResponse.of(invTransaction, item, accounts);
    }

    @Transactional
    public InfoResponse processSave(RequestContext context, Long invHeaderId, InvTransactionRequest request) {
        // Thong tin loi
        Map<Long, List<InfoMessageDTO>> infoMessages;

        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);

        // Chi xoa duoc khi PO Header o trang thai MOI
        if (!Objects.equals(invHeader.getStatus(), STATUS_NEW)) {
            throw new BusinessException(ValidationCode.not_support_state);
        }

        Long invHeaderSiteId = invHeader.getSiteId();
        String invHeaderTransaction = invHeader.getTransCode().split("-")[0];

        Set<String> allowedTransactions = Set.of(
                ApplicationConstants.TransactionType.GI.name(),
                ApplicationConstants.TransactionType.GR.name()
        );

        if (allowedTransactions.contains(invHeaderTransaction)) {
            if (ObjectUtils.isEmpty(invHeaderSiteId)) {
                throw new BusinessException(ValidationCode.inv_header_validate_required_site_id);
            }

            // Kiem tra ton tai SiteId
            siteService.findById(context, invHeaderSiteId);
        }

        TransactionType transactionType = TransactionType.valueOf(invHeader.getTransaction());
        switch (transactionType) {
            // Xu ly Nhap kho
            case GR -> infoMessages = processSaveByGR(context, invHeader, request);
            // Xu ly xuat kho
            case GI -> infoMessages = processSaveByGI(context, invHeader, request);
            default -> throw new BusinessException(ValidationCode.not_found_data_save);
        }

        InfoResponse response = InfoResponse.builder()
                .build();
        if (ObjectUtils.isNotEmpty(infoMessages)) {
            response.setError(true);
            response.setInfoMessages(infoMessages);
        }

        return response;
    }

    public Map<Long, List<InfoMessageDTO>> processSaveByGR(RequestContext context, InvHeader invHeader, InvTransactionRequest request) {
        boolean showError = request.isShowError();
        // Thong tin loi
        Map<Long, List<InfoMessageDTO>> infoMessages = new LinkedHashMap<>();

        Set<Long> deleteIds = request.getDeleteIds();
        List<InvTransactionDTO> DTOs = request.getTransactions();

        if (ObjectUtils.isEmpty(DTOs) && ObjectUtils.isEmpty(deleteIds)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        boolean isGR = invHeader.getTransaction().equalsIgnoreCase(TransactionType.GR.getValue())
                && invHeader.getTransCode().equalsIgnoreCase("GR-PO");

        // Set<Long> ids = DTOs.stream().filter(Objects::nonNull).map(InvTransactionDTO::getId).collect(Collectors.toSet());
        Set<String> refCodes = new HashSet<>();
        Map<String, Double> updateQuantityGRByMap = new HashMap<>();
        // Map<String, Double> exitsQuantityGRByMap = new HashMap<>();

        // Lay du lieu ItemDTO
        Map<Long, ItemDTO> itemDTOByMap = itemCacheService.getMapDTOByIds(context, null);

        // Lay du lieu hien tai
        Map<Long, InvTransaction> existTransactionByMap = new HashMap<>();
        invTransactionRepo.getInvTransactionBy(context.getCompanyId(), invHeader.getId(), deleteIds).forEach(transaction -> {
            String refCode = transaction.getRefCode();

            if (isGR && ObjectUtils.isNotEmpty(refCode)) {
                refCodes.add(refCode);
            }

            ItemDTO itemDTO = itemDTOByMap.getOrDefault(transaction.getItemId(), new ItemDTO());

            // Quy doi so luong
            Double baseQuantity = transaction.getQuantity();
            if (!Objects.equals(itemDTO.getUnit(), transaction.getUnit())) {
                Map<String, Double> itemExchangeByMap = UnitConverter.convertAll(itemDTO, transaction.getUnit(), transaction.getQuantity());
                baseQuantity = itemExchangeByMap.get(itemDTO.getUnit());

                // Kiem tra du lieu quy doi
                if (baseQuantity == null || baseQuantity == 0) {
                    handleInfoMessages(
                            showError, infoMessages, transaction.getId(), "quantity",
                            ValidationCode.transaction_validate_not_found_quantity_exchange
                    );
                    return;
                }
            }

            if (ObjectUtils.isNotEmpty(refCode)) {
                updateQuantityGRByMap.merge(refCode, baseQuantity, Double::sum);
            }

            /*if (ObjectUtils.isNotEmpty(refCode) && !ids.contains(transaction.getId())) {
                updateQuantityGRByMap.merge(refCode, baseQuantity, Double::sum);
            } else {
                exitsQuantityGRByMap.merge(refCode, baseQuantity, Double::sum);
            }*/

            existTransactionByMap.put(transaction.getId(), transaction);
        });

        // Du lieu map cua GR
        Map<String, GrTransactionDTO> grTransactionDTOByMap = new HashMap<>();
        // Map code → itemId (Phuc vu quy doi ve cho GR)
        Map<String, ItemBaseDTO> itemBaseDTOByMap = new HashMap<>();

        // Du lieu o noi khac neu la GR
        if (isGR) {
            invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), refCodes, invHeader.getId())
                    .forEach(transaction -> {
                        String refCode = transaction.getRefCode();
                        Long itemId = transaction.getItemId();

                        ItemDTO itemDTO = itemDTOByMap.getOrDefault(itemId, new ItemDTO());

                        // Quy doi so luong
                        Double baseQuantity = transaction.getQuantity();
                        if (!Objects.equals(itemDTO.getUnit(), transaction.getUnit())) {
                            Map<String, Double> itemExchangeByMap = UnitConverter.convertAll(itemDTO, transaction.getUnit(), transaction.getQuantity());
                            baseQuantity = itemExchangeByMap.get(itemDTO.getUnit());

                            // Kiem tra du lieu quy doi
                            if (baseQuantity == null || baseQuantity == 0) {
                                handleInfoMessages(
                                        showError, infoMessages, transaction.getId(), "quantity",
                                        ValidationCode.transaction_validate_not_found_quantity_exchange
                                );
                                return;
                            }
                        }

                        if (ObjectUtils.isNotEmpty(refCode)) {
                            updateQuantityGRByMap.merge(refCode, baseQuantity, Double::sum);
                        }
                    });

            List<GrTransactionDTO> grTransactions =
                    sharedGrTransactionAPI.getByCodes(context.getCompanyId(), context.getRequester(), refCodes);

            if (ObjectUtils.isNotEmpty(grTransactions)) {
                for (GrTransactionDTO dto : grTransactions) {
                    String code = dto.getCode();
                    if (code == null) continue;
                    grTransactionDTOByMap.put(code, dto);

                    ItemBaseDTO itemBaseDTO = ItemBaseDTO.builder()
                            .itemId(dto.getItemId())
                            .unit(dto.getUnit())
                            .quantity(dto.getQuantity())
                            .build();
                    itemBaseDTOByMap.put(code, itemBaseDTO);
                }
            }
        }

        // Xoa du lieu InvTransaction va InvAccounting (Xu ly chi xoa thi xoa xong dung ham luon)
        if (ObjectUtils.isNotEmpty(deleteIds) && !deleteIds.contains(-1L) && ObjectUtils.isEmpty(DTOs)) {
            invTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
            invAccountingRepo.deleteByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), deleteIds);

            // Cap nhap lai du lieu cho lenh nhap kho GR
            if (isGR) {
                /*Map<String, Double> mergedUpdateMap = new HashMap<>();

                // Gop 2 map: updateQuantityGRByMap + exitsQuantityGRByMap
                Stream.of(updateQuantityGRByMap, exitsQuantityGRByMap)
                        .forEach(map -> map.forEach((refCode, qty) ->
                                mergedUpdateMap.merge(refCode, qty, Double::sum))
                        );*/

                // Tao map moi de tranh modify khi dang duyet
                Map<String, Double> convertedMap = UnitConverter.convertToBaseQuantity(updateQuantityGRByMap, itemBaseDTOByMap, itemDTOByMap);
                sharedGrTransactionAPI.updateQuantityInv(context.getCompanyId(), context.getRequester(), convertedMap);
            }

            return new HashMap<>();
        }

        Set<Long> locationIds = DTOs.stream().map(InvTransactionDTO::getLocationId).collect(Collectors.toSet());
        Map<Long, WarehouseResponse> warehouseResponseByMap = warehouseService
                .findWarehouseByIds(context, locationIds)
                .collect(Collectors.toMap(WarehouseResponse::getLocationId, Function.identity()));

        Set<Long> warehouseIds = new HashSet<>();

        // Gan du lieu va Validate
        DTOs.forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id < 0) {
                dto.setId(newId);
            }

            Long itemId = dto.getItemId();
            if (ObjectUtils.isEmpty(itemId)) {
                handleInfoMessages(
                        showError, infoMessages, id, "item",
                        ValidationCode.inv_header_validate_required_item_id
                );
            }

            Long locationId = dto.getLocationId();
            if (ObjectUtils.isNotEmpty(locationId)) {
                warehouseIds.add(locationId);
            }

            WarehouseResponse warehouseResponse = warehouseResponseByMap.get(locationId);
            if (ObjectUtils.isNotEmpty(warehouseResponse)) {
                Long warehouseId = warehouseResponse.getId();
                if (ObjectUtils.isEmpty(warehouseId)) {
                    handleInfoMessages(
                            showError, infoMessages, id, "warehouse",
                            ValidationCode.inv_header_validate_required_warehouse_id
                    );
                }
                dto.setWarehouseId(warehouseId);
                warehouseIds.add(warehouseId);
            }
        });

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            return infoMessages;
        }

        // Lay du lieu Warehouse
        Map<Long, Warehouse> warehouseByMap = warehouseService.findByIds(context, warehouseIds)
                .collect(Collectors.toMap(Warehouse::getId, warehouse -> warehouse));

        // List<InvTransaction> processEntities = new ArrayList<>();

        Map<String, Double> updateGRByMap = new HashMap<>();

        for (InvTransactionDTO dto : DTOs) {
            Long id = dto.getId();
            Long checkId = dto.getCheckId();
            Long itemId = dto.getItemId();
            Long locationId = dto.getLocationId();
            double quantity = dto.getQuantity();

            Long oldItemId = null;
            String oldUnit = null;
            double oldQuantity = 0.0;

            ItemDTO itemDTO = itemDTOByMap.getOrDefault(itemId, new ItemDTO());
            if (ObjectUtils.isEmpty(itemDTO.getId())) {
                handleInfoMessages(
                        showError, infoMessages, checkId, "item",
                        ValidationCode.item_validate_not_found
                );
            }

            if (ObjectUtils.isNotEmpty(locationId) && ObjectUtils.isEmpty(dto.getLocationCode())) {
                Warehouse location = warehouseByMap.get(locationId);
                if (ObjectUtils.isNotEmpty(location)) {
                    String pathCode = Optional.ofNullable(location.getPathCode()).orElse("");
                    String locationCode = pathCode.isEmpty()
                            ? location.getCode()
                            : pathCode + "||" + location.getCode();
                    dto.setLocationCode(locationCode);
                }
            }

            dto.setItemCode(itemDTO.getCode());

            InvTransaction transaction = existTransactionByMap.get(id);
            if (ObjectUtils.isEmpty(transaction)) {
                dto.setCode(generateCode(context, invHeader));
                dto.setSiteId(invHeader.getSiteId());
                dto.setInvHeaderId(invHeader.getId());

                transaction = InvTransaction.of(context, dto);
            } else {
                oldItemId = transaction.getItemId();
                oldQuantity = transaction.getQuantity();
                oldUnit = transaction.getUnit();
                transaction.update(context, dto);
            }

            if (isGR) {
                String refCode = dto.getRefCode();
                GrTransactionDTO grTransactionDTO = grTransactionDTOByMap.getOrDefault(refCode, new GrTransactionDTO());
                String grUnit = grTransactionDTO.getUnit();
                double grQuantity = grTransactionDTO.getQuantity();
                Long grItemId = grTransactionDTO.getItemId();

                // Hang hoa trong lenh nhap
                ItemDTO grItemDTO = itemDTOByMap.get(grItemId);
                Map<String, Double> grItemExchangeByMap = UnitConverter.convertAll(grItemDTO, grUnit, grQuantity);
                double baseGrQuantity = grItemExchangeByMap.getOrDefault(grItemDTO.getUnit(), 0.0);

                // Hang hoa cu
                double baseOldQuantity = 0.0;
                ItemDTO oldItemDTO = itemDTOByMap.get(oldItemId);
                if (oldQuantity > 0 && ObjectUtils.isNotEmpty(oldItemDTO)) {
                    Map<String, Double> oldItemExchangeByMap = UnitConverter.convertAll(oldItemDTO, oldUnit, oldQuantity);
                    baseOldQuantity = oldItemExchangeByMap.getOrDefault(oldItemDTO.getUnit(), 0.0);
                }

                // Hang hoa moi
                double baseNewQuantity = 0.0;
                if (ObjectUtils.isNotEmpty(itemDTO.getId())) {
                    Map<String, Double> newItemExchangeByMap = UnitConverter.convertAll(itemDTO, dto.getUnit(), quantity);
                    baseNewQuantity = newItemExchangeByMap.getOrDefault(itemDTO.getUnit(), 0.0);
                }

                // Xu ly Update Quantity cho Lenh nhap kho GR
                ValidateUtils.validateAndUpdateQuantity(
                        showError,
                        infoMessages,
                        id,
                        refCode,
                        baseNewQuantity,
                        baseOldQuantity,
                        baseGrQuantity,
                        updateQuantityGRByMap,
                        updateGRByMap,
                        ValidationCode.transaction_validate_check_value_gr_quantity_exceed
                );
            }

            // 1 lan nua Validate du lieu
            validateConfirm(showError, infoMessages, transaction);

            // processEntities.add(transaction);

            // Cap nhap du lieu giao dich
            existTransactionByMap.put(transaction.getId(), transaction);
        }

        // Neu co loi tra ra loi
        if (ObjectUtils.isNotEmpty(infoMessages)) {
            return infoMessages;
        }

        // Xu ly luu thong tin account
        // invAccountingService.processInvAccounting(context, invHeader, processEntities, itemDTOByMap);

        List<InvTransaction> processEntities = existTransactionByMap.values().stream().toList();

        // Tinh tong
        BigDecimal invTotalAmount = getTotalAmount(processEntities);
        invHeader.setTotalAmount(invTotalAmount.doubleValue());

        // Save InvHeader
        invHeaderRepo.save(invHeader);

        // Xoa du lieu InvTransaction va InvAccounting
        if (ObjectUtils.isNotEmpty(deleteIds) && !deleteIds.contains(-1L) && ObjectUtils.isNotEmpty(DTOs)) {
            invTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
            invAccountingRepo.deleteByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), deleteIds);
        }

        // Save List Inv Transaction
        invTransactionRepo.saveAll(processEntities);

        if (isGR && ObjectUtils.isNotEmpty(updateGRByMap)) {
            Map<String, Double> convertedMap = UnitConverter.convertToBaseQuantity(updateGRByMap, itemBaseDTOByMap, itemDTOByMap);
            sharedGrTransactionAPI.updateQuantityInv(context.getCompanyId(), context.getRequester(), convertedMap);
        }

        return infoMessages;
    }

    public Map<Long, List<InfoMessageDTO>> processSaveByGI(RequestContext context, InvHeader invHeader, InvTransactionRequest request) {
        boolean showError = request.isShowError();

        // Thong tin loi
        Map<Long, List<InfoMessageDTO>> infoMessages = new LinkedHashMap<>();

        Set<Long> deleteIds = request.getDeleteIds();
        List<InvTransactionDTO> DTOs = request.getTransactions();

        if (ObjectUtils.isEmpty(DTOs) && ObjectUtils.isEmpty(deleteIds)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        boolean isDO = invHeader.getTransaction().equalsIgnoreCase(TransactionType.GI.getValue())
                && invHeader.getTransCode().equalsIgnoreCase("GI-SO");

        // Set<Long> ids = DTOs.stream().filter(Objects::nonNull).map(InvTransactionDTO::getId).collect(Collectors.toSet());
        Set<String> refCodes = new HashSet<>();
        Map<String, Double> updateQuantityDOByMap = new HashMap<>();
        // Map<String, Double> exitsQuantityDOByMap = new HashMap<>();

        // Lay du lieu ItemDTO
        Map<Long, ItemDTO> itemDTOByMap = itemCacheService.getMapDTOByIds(context, null);

        // Lay du lieu hien tai
        Map<Long, InvTransaction> existTransactionByMap = new HashMap<>();
        invTransactionRepo.getInvTransactionBy(context.getCompanyId(), invHeader.getId(), deleteIds)
                .forEach(transaction -> {
                    String refCode = transaction.getRefCode();

                    if (isDO && ObjectUtils.isNotEmpty(refCode)) {
                        refCodes.add(refCode);
                    }

                    ItemDTO itemDTO = itemDTOByMap.get(transaction.getItemId());

                    // Quy doi so luong
                    Double baseQuantity = transaction.getQuantity();
                    if (!Objects.equals(itemDTO.getUnit(), transaction.getUnit())) {
                        Map<String, Double> itemExchangeByMap = UnitConverter.convertAll(itemDTO, transaction.getUnit(), transaction.getQuantity());
                        baseQuantity = itemExchangeByMap.get(itemDTO.getUnit());

                        // Kiem tra du lieu quy doi
                        if (baseQuantity == null || baseQuantity == 0) {
                            handleInfoMessages(
                                    showError, infoMessages, transaction.getId(), "quantity",
                                    ValidationCode.transaction_validate_not_found_quantity_exchange
                            );
                            return;
                        }
                    }

                    if (ObjectUtils.isNotEmpty(refCode)) {
                        updateQuantityDOByMap.merge(refCode, baseQuantity, Double::sum);
                    }

                    /*if (ObjectUtils.isNotEmpty(refCode) && !ids.contains(transaction.getId())) {
                        updateQuantityDOByMap.merge(refCode, baseQuantity, Double::sum);
                    } else {
                        exitsQuantityDOByMap.merge(refCode, baseQuantity, Double::sum);
                    }*/

                    existTransactionByMap.put(transaction.getId(), transaction);
                });

        // Du lieu map cua DO
        Map<String, DoTransactionDTO> doTransactionDTOByMap = new HashMap<>();
        // Map code → itemId (Phuc vu quy doi ve cho DO)
        Map<String, ItemBaseDTO> itemBaseDTOByMap = new HashMap<>();

        // Du lieu o noi khac neu la DO
        if (isDO) {
            invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), refCodes, invHeader.getId())
                    .forEach(transaction -> {
                        String refCode = transaction.getRefCode();
                        Long itemId = transaction.getItemId();

                        ItemDTO itemDTO = itemDTOByMap.getOrDefault(itemId, new ItemDTO());

                        // Quy doi so luong
                        Double baseQuantity = transaction.getQuantity();
                        if (!Objects.equals(itemDTO.getUnit(), transaction.getUnit())) {
                            Map<String, Double> itemExchangeByMap = UnitConverter.convertAll(itemDTO, transaction.getUnit(), transaction.getQuantity());
                            baseQuantity = itemExchangeByMap.get(itemDTO.getUnit());

                            // Kiem tra du lieu quy doi
                            if (baseQuantity == null || baseQuantity == 0) {
                                handleInfoMessages(
                                        showError, infoMessages, transaction.getId(), "quantity",
                                        ValidationCode.transaction_validate_not_found_quantity_exchange
                                );
                                return;
                            }
                        }

                        if (ObjectUtils.isNotEmpty(refCode)) {
                            updateQuantityDOByMap.merge(refCode, baseQuantity, Double::sum);
                        }
                    });

            List<DoTransactionDTO> doTransactions =
                    sharedDoTransactionAPI.getByCodes(context.getCompanyId(), context.getRequester(), refCodes);

            if (ObjectUtils.isNotEmpty(doTransactions)) {
                for (DoTransactionDTO dto : doTransactions) {
                    String code = dto.getCode();
                    if (code == null) continue;
                    doTransactionDTOByMap.put(code, dto);

                    ItemBaseDTO itemBaseDTO = ItemBaseDTO.builder()
                            .itemId(dto.getItemId())
                            .unit(dto.getUnit())
                            .quantity(dto.getQuantity())
                            .build();
                    itemBaseDTOByMap.put(code, itemBaseDTO);
                }
            }
        }

        // Xoa du lieu InvTransaction va InvAccounting (Xu ly chi xoa thi xoa xong dung ham luon)
        if (ObjectUtils.isNotEmpty(deleteIds) && !deleteIds.contains(-1L) && ObjectUtils.isEmpty(DTOs)) {
            invTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
            invAccountingRepo.deleteByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), deleteIds);

            // Cap nhap lai du lieu cho lenh xuat kho DO
            if (isDO) {
                /*Map<String, Double> mergedUpdateMap = new HashMap<>();

                // Gop 2 map: updateQuantityDOByMap + exitsQuantityDOByMap
                Stream.of(updateQuantityDOByMap, exitsQuantityDOByMap)
                        .forEach(map -> map.forEach((refCode, qty) ->
                                mergedUpdateMap.merge(refCode, qty, Double::sum))
                        );*/

                // Tao map moi de tranh modify khi dang duyet
                Map<String, Double> convertedMap = UnitConverter.convertToBaseQuantity(updateQuantityDOByMap, itemBaseDTOByMap, itemDTOByMap);
                sharedDoTransactionAPI.updateQuantityInv(context.getCompanyId(), context.getRequester(), convertedMap);
            }

            return new HashMap<>();
        }

        Set<Long> invTransactionIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> siteIds = Set.of(invHeader.getSiteId());
        Set<Long> lotIds = new HashSet<>();

        // Gan du lieu va Validate
        DTOs.forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id > 0) {
                invTransactionIds.add(id);
            } else {
                dto.setId(newId);
            }

            Long itemId = dto.getItemId();
            if (ObjectUtils.isEmpty(itemId)) {
                handleInfoMessages(
                        showError, infoMessages, id, "item",
                        ValidationCode.inv_header_validate_required_item_id
                );
            }
            itemIds.add(itemId);

            Long warehouseId = dto.getWarehouseId();
            if (ObjectUtils.isNotEmpty(warehouseId)) {
                warehouseIds.add(warehouseId);
            }

            List<LotMasterDTO> lotMasterDTOs = dto.getLotMasterDTOs();
            if (ObjectUtils.isNotEmpty(lotMasterDTOs)) {
                Set<Long> findLotIds = lotMasterDTOs.stream()
                        .map(LotMasterDTO::getId)
                        .filter(ObjectUtils::isNotEmpty)
                        .collect(Collectors.toSet());
                if (ObjectUtils.isNotEmpty(findLotIds)) {
                    lotIds.addAll(findLotIds);
                }
            }
        });

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            return infoMessages;
        }

        // Gan gia tri default
        if (ObjectUtils.isEmpty(lotIds)) {
            lotIds.add(-1L);
        }

        // Lay thong tin Lot (Mac dinh la FIFO)
        List<LotMasterDTO> lotMasterDTOs = new ArrayList<>();
        Map<Long, LotMasterDTO> lotMasterDTOByMap = lotMasterRepo.getLotMasterDTOsBy(context.getCompanyId(), lotIds, itemIds, siteIds, warehouseIds, 1)
                .peek(lotMasterDTOs::add)
                .collect(Collectors.toMap(LotMasterDTO::getId, Function.identity(), (a, b) -> a));

        // Lay du lieu Warehouse
        Map<Long, Warehouse> warehouseByMap = warehouseService.findByIds(context, warehouseIds)
                .collect(Collectors.toMap(Warehouse::getId, warehouse -> warehouse));

        // Map du lieu voi Item Warehouse
        Map<String, ItemWarehouse> itemWarehouseByMap = itemWarehouseRepo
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

        // Lay thong tin So kha dung cua Lot dang Pick
        Map<Long, Double> lotAvailableByMap = lotTransactionRepo.getPickByTransactionsRaw(context.getCompanyId(), invTransactionIds)
                .stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (Double) row[1]
                ));

        // List<InvTransaction> processEntities = new ArrayList<>();
        // List<ItemWarehouseHistory> itemWarehouseHistories = new ArrayList<>();
        // List<LotHistory> lotHistories = new ArrayList<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();
        Set<Long> deleteLotByTranIds = new HashSet<>();
        Map<String, Double> updateDOByMap = new HashMap<>();

        for (InvTransactionDTO dto : DTOs) {
            Long id = dto.getId();
            Long checkId = dto.getCheckId();
            Long itemId = dto.getItemId();
            Long warehouseId = dto.getWarehouseId();
            double quantity = dto.getQuantity();

            Long oldItemId = null;
            String oldUnit = null;
            double oldQuantity = 0.0;

            ItemDTO itemDTO = itemDTOByMap.getOrDefault(itemId, new ItemDTO());
            if (ObjectUtils.isEmpty(itemDTO.getId())) {
                handleInfoMessages(
                        showError, infoMessages, checkId, "item",
                        ValidationCode.item_validate_not_found
                );
            }

            Warehouse warehouse = warehouseByMap.getOrDefault(warehouseId, new Warehouse());
            if (ObjectUtils.isEmpty(warehouse.getId())) {
                handleInfoMessages(
                        showError, infoMessages, checkId, "warehouse",
                        ValidationCode.warehouse_validate_not_found
                );
            }

            String pricingMethod = itemDTO.getPricingMethod();
            boolean isMethodLot = Objects.equals(pricingMethod, PricingMethod.LOT.name());
            /*if (isMethodLot) {
                quantity = lotMasterDTOs.stream().map(LotMasterDTO::getAvailable).reduce(0.0, Double::sum);
            }*/

            dto.setItemCode(itemDTO.getCode());

            InvTransaction invTransaction = existTransactionByMap.get(id);
            if (ObjectUtils.isEmpty(invTransaction)) {
                dto.setCode(generateCode(context, invHeader));
                dto.setSiteId(invHeader.getSiteId());
                dto.setInvHeaderId(invHeader.getId());

                invTransaction = InvTransaction.of(context, dto);
            } else {
                oldItemId = invTransaction.getItemId();
                oldUnit = invTransaction.getUnit();
                oldQuantity = invTransaction.getQuantity();
                invTransaction.update(context, dto);

                // Xoa du lieu Lot Transaction cu neu co
                deleteLotByTranIds.add(invTransaction.getId());
            }

            // 1 lan nua Validate du lieu
            validateConfirm(showError, infoMessages, invTransaction);

            // Xu ly phuong phap tinh gia danh cho Xuat hang
            if (Objects.equals(dto.getQuantity(), invTransaction.getQuantity())
                    && !Objects.equals(dto.getUnitCost(), invTransaction.getUnitCost())) {
                continue;
            }

            Double baseQuantity = dto.getQuantity();
            String baseUnit = dto.getUnit();
            if (ObjectUtils.isNotEmpty(dto.getUnit())
                    && ObjectUtils.isNotEmpty(itemDTO.getUnit())
                    && !Objects.equals(dto.getUnit(), itemDTO.getUnit())
            ) {
                baseQuantity = itemExchangeService.convertQuantity(context, dto.getItemId(), dto.getUnit(), itemDTO.getUnit(), dto.getQuantity());
                baseUnit = itemDTO.getUnit();

                if (ObjectUtils.isEmpty(baseQuantity) || baseQuantity <= 0) {
                    handleInfoMessages(
                            showError, infoMessages, id, "quantity",
                            ValidationCode.request_invalid
                    );
                }
            }

            // Xu ly theo phuong thuc Dich danh
            if (isMethodLot) {
                lotService.processUpdateLot(
                        context, showError, infoMessages, checkId, baseQuantity, baseUnit,
                        invHeader, invTransaction, dto.getLotMasterDTOs(), lotMasterDTOs,
                        lotTransactions, lotMasterDTOByMap
                );
            } else {
                double remainQuantity = lotService.processUpdateLot(
                        context, showError, infoMessages, checkId, dto.getItemId(), dto.getSiteId(), dto.getWarehouseId(), pricingMethod,
                        baseQuantity, invHeader, invTransaction, lotMasterDTOs,
                        lotTransactions, lotAvailableByMap, itemSiteByMap
                );

                if (remainQuantity > 0) {
                    handleInfoMessages(
                            showError, infoMessages, id, "remainQuantity",
                            ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity
                    );
                }
            }

            if (isDO) {
                String refCode = dto.getRefCode();
                DoTransactionDTO doTransactionDTO = doTransactionDTOByMap.getOrDefault(refCode, new DoTransactionDTO());
                Long doItemId = doTransactionDTO.getItemId();
                String doUnit = doTransactionDTO.getUnit();
                double doQuantity = doTransactionDTO.getQuantity();

                // Hang hoa trong lenh nhap
                ItemDTO doItemDTO = itemDTOByMap.get(doItemId);
                Map<String, Double> doItemExchangeByMap = UnitConverter.convertAll(doItemDTO, doUnit, doQuantity);
                double baseDoQuantity = doItemExchangeByMap.getOrDefault(doItemDTO.getUnit(), 0.0);

                // Hang hoa cu
                double baseOldQuantity = 0.0;
                ItemDTO oldItemDTO = itemDTOByMap.get(oldItemId);
                if (oldQuantity > 0 && ObjectUtils.isNotEmpty(oldItemDTO)) {
                    Map<String, Double> oldItemExchangeByMap = UnitConverter.convertAll(oldItemDTO, oldUnit, oldQuantity);
                    baseOldQuantity = oldItemExchangeByMap.getOrDefault(oldItemDTO.getUnit(), 0.0);
                }

                // Hang hoa moi
                double baseNewQuantity = 0.0;
                if (ObjectUtils.isNotEmpty(itemDTO.getId())) {
                    Map<String, Double> newItemExchangeByMap = UnitConverter.convertAll(itemDTO, dto.getUnit(), quantity);
                    baseNewQuantity = newItemExchangeByMap.getOrDefault(itemDTO.getUnit(), 0.0);
                }

                // Xu ly Update Quantity cho Lenh xuat kho DO
                ValidateUtils.validateAndUpdateQuantity(
                        showError,
                        infoMessages,
                        id,
                        refCode,
                        baseNewQuantity,
                        baseOldQuantity,
                        baseDoQuantity,
                        updateQuantityDOByMap,
                        updateDOByMap,
                        ValidationCode.transaction_validate_check_value_do_quantity_exceed
                );
            } else {
                // Cap nhap so luong kho
                itemWarehouseService.updateWarehouseQuantity(
                        context, showError, infoMessages, itemWarehouseByMap, id, baseUnit,
                        dto.getItemId(), dto.getSiteId(), dto.getWarehouseId(),
                        baseQuantity, oldQuantity
                );
            }

            // processEntities.add(invTransaction);

            // Cap nhap du lieu giao dich
            existTransactionByMap.put(invTransaction.getId(), invTransaction);
        }

        // Neu co loi tra ra loi
        if (ObjectUtils.isNotEmpty(infoMessages)) {
            return infoMessages;
        }

        List<InvTransaction> processEntities = existTransactionByMap.values().stream().toList();

        // Xu ly luu thong tin account
        // invAccountingService.processInvAccounting(context, invHeader, processEntities, itemDTOByMap);

        // Tinh tong
        BigDecimal invTotalAmount = getTotalAmount(processEntities);
        invHeader.setTotalAmount(invTotalAmount.doubleValue());
        // Save InvHeader
        invHeaderRepo.save(invHeader);

        // Xoa du lieu InvTransaction va InvAccounting
        if (ObjectUtils.isNotEmpty(deleteIds) && !deleteIds.contains(-1L) && ObjectUtils.isNotEmpty(DTOs)) {
            invTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
            invAccountingRepo.deleteByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), deleteIds);
        }

        // Xoa du lieu Lot Transactionn neu co (Danh cho xuat kho)
        if (ObjectUtils.isNotEmpty(deleteLotByTranIds)) {
            lotTransactionRepo.deleteByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), deleteLotByTranIds);
        }

        // Save List Lot Master
        // lotMasterRepo.saveAll(lotMasters);
        // Save List Lot History
        /*if (ObjectUtils.isNotEmpty(lotHistories)) {
            lotHistoryRepo.saveAll(lotHistories);
        }*/
        // Save List Lot Transaction
        if (ObjectUtils.isNotEmpty(lotTransactions)) {
            lotTransactionRepo.saveAll(lotTransactions);
        }
        // Save List Item Warehouse
        itemWarehouseRepo.saveAll(itemWarehouseByMap.values());
        // Save List Item Warehouse History
        /*if (ObjectUtils.isNotEmpty(itemWarehouseHistories)) {
            itemWarehouseHistoryRepo.saveAll(itemWarehouseHistories);
        }*/

        // Save List Inv Transaction
        invTransactionRepo.saveAll(processEntities);

        if (isDO && ObjectUtils.isNotEmpty(updateDOByMap)) {
            Map<String, Double> convertedMap = UnitConverter.convertToBaseQuantity(updateDOByMap, itemBaseDTOByMap, itemDTOByMap);
            sharedDoTransactionAPI.updateQuantityInv(context.getCompanyId(), context.getRequester(), convertedMap);
        }

        return infoMessages;
    }

    /**
     * Luu danh sach Inv Transaction Nhap kho tu nguon PO
     */
    @Transactional
    public InfoResponse processSaveByGR(RequestContext context, Long invHeaderId, boolean showError, List<InvTransactionGrRequest> requests) {
        if (ObjectUtils.isEmpty(requests)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        InfoResponse response = InfoResponse.builder().error(false).build();
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        InvHeader invHeader = invHeaderRepo
                .findByCompanyIdAndId(context.getCompanyId(), invHeaderId)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, invHeaderId));

        // Chi cho phep thao tac voi Tao moi
        if (!Objects.equals(invHeader.getStatus(), STATUS_NEW)) {
            throw new BusinessException(ValidationCode.not_support_state);
        }

        Map<Long, InvTransactionGrRequest> headerRequestByMap = new HashMap<>();
        Map<Long, InvTransactionGrRequest> transactionRequestByMap = new HashMap<>();

        requests.forEach(request -> {
            if (ObjectUtils.isEmpty(request.getId())) {
                throw new BusinessException(ValidationCode.transaction_validate_not_blank_id);
            }
            if (ObjectUtils.isEmpty(request.getType())) {
                throw new BusinessException(ValidationCode.transaction_validate_not_blank_type);
            }

            if ("HEADER".equalsIgnoreCase(request.getType())) {
                headerRequestByMap.put(request.getId(), request);
            } else if ("ITEM".equalsIgnoreCase(request.getType())) {
                transactionRequestByMap.put(request.getId(), request);
            }
        });

        GrRequest grRequest = GrRequest
                .builder()
                .headerIds(headerRequestByMap.keySet())
                .transactionIds(transactionRequestByMap.keySet())
                .build();
        GrResponse grResponse = sharedGrTransactionAPI.getListBy(context.getCompanyId(), context.getRequester(), grRequest);

        List<GrTransactionDTO> allDTOs = new ArrayList<>();
        if (ObjectUtils.isNotEmpty(grResponse.getListByHeaderIds())) {
            allDTOs.addAll(grResponse.getListByHeaderIds());
        }
        if (ObjectUtils.isNotEmpty(grResponse.getListByTransactionIds())) {
            allDTOs.addAll(grResponse.getListByTransactionIds());
        }

        if (ObjectUtils.isEmpty(allDTOs)) {
            throw new BusinessException(ValidationCode.not_found_data_save);
        }

        Set<String> grCodes = new HashSet<>();
        Map<String, ItemBaseDTO> itemBaseDTOByMap = new HashMap<>();

        for (GrTransactionDTO dto : allDTOs) {
            if (ObjectUtils.isNotEmpty(dto.getCode())) grCodes.add(dto.getCode());

            ItemBaseDTO itemBaseDTO = ItemBaseDTO.builder()
                    .itemId(dto.getItemId())
                    .unit(dto.getUnit())
                    .quantity(dto.getQuantity())
                    .build();
            itemBaseDTOByMap.put(dto.getCode(), itemBaseDTO);
        }

        // Lay du lieu ItemDTO
        Map<Long, ItemDTO> itemDTOByMap = itemCacheService.getMapDTOByIds(context, null);

        // Du lieu hien tai
        Map<String, InvTransaction> existTransactionByMap = new HashMap<>();
        invTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), invHeaderId).forEach(transaction -> {
            String refCode = transaction.getRefCode();
            String key = StringUtils.buildMultiKey(invHeaderId, refCode);
            existTransactionByMap.put(key, transaction);
        });

        // Du lieu o noi khac
        Map<String, Double> quantityUsedInGRByMap = new HashMap<>();
        invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), grCodes, invHeader.getId())
                .forEach(transaction -> {
                    String refCode = transaction.getRefCode();
                    Long itemId = transaction.getItemId();

                    ItemDTO itemDTO = itemDTOByMap.getOrDefault(itemId, new ItemDTO());

                    // Quy doi so luong
                    Double baseQuantity = transaction.getQuantity();
                    if (!Objects.equals(itemDTO.getUnit(), transaction.getUnit())) {
                        Map<String, Double> itemExchangeByMap = UnitConverter.convertAll(itemDTO, transaction.getUnit(), transaction.getQuantity());
                        baseQuantity = itemExchangeByMap.get(itemDTO.getUnit());

                        // Kiem tra du lieu quy doi
                        if (baseQuantity == null || baseQuantity == 0) {
                            handleInfoMessages(
                                    showError, infoMessages, transaction.getId(), "quantity",
                                    ValidationCode.transaction_validate_not_found_quantity_exchange
                            );
                            return;
                        }
                    }

                    if (ObjectUtils.isNotEmpty(refCode)) {
                        quantityUsedInGRByMap.merge(refCode, baseQuantity, Double::sum);
                    }
                });

        // Du lieu cap nhap sang ben Lenh nhap kho
        Map<String, Double> updateGRByMap = new HashMap<>();

        // Xu ly lay ra nhung thang chua co de them moi
        for (GrTransactionDTO dto : allDTOs) {
            Long id = dto.getId();
            String code = dto.getCode();
            Long itemId = dto.getItemId();
            String key = StringUtils.buildMultiKey(invHeaderId, code);

            // So luong cu
            Double oldQuantity = 0.0;
            String oldUnit = null;
            Long oldItemId = null;

            ItemDTO itemDTO = itemDTOByMap.getOrDefault(itemId, new ItemDTO());
            if (ObjectUtils.isEmpty(itemDTO.getId())) {
                handleInfoMessages(
                        showError, infoMessages, id, "item",
                        ValidationCode.item_validate_not_found
                );
            }

            InvTransactionGrRequest req = headerRequestByMap.getOrDefault(dto.getGrHeaderId(),
                    transactionRequestByMap.getOrDefault(dto.getId(), new InvTransactionGrRequest()));

            BigDecimal quantity = BigDecimal.valueOf(ObjectUtils.isNotEmpty(req.getQuantity()) ? req.getQuantity() : dto.getQuantity());
            BigDecimal unitCost = ObjectUtils.isNotEmpty(req.getUnitCost()) ? BigDecimal.valueOf(req.getUnitCost()) : dto.getUnitCost();
            BigDecimal totalAmount = quantity.multiply(unitCost);

            InvTransaction invTransaction = existTransactionByMap.get(key);
            if (ObjectUtils.isEmpty(invTransaction)) {
                String itemCode = Optional.of(itemDTO.getCode()).orElse(null);
                String invCode = generateCode(context, invHeader);

                invTransaction = InvTransaction.build(
                        context, invHeader, dto, itemCode,
                        quantity, unitCost, totalAmount, invCode
                );

                // 1 lan nua Validate du lieu
                validateConfirm(showError, infoMessages, invTransaction);
            } else {
                oldItemId = invTransaction.getItemId();
                oldUnit = invTransaction.getUnit();
                oldQuantity = invTransaction.getQuantity();
                invTransaction.setQuantity(quantity.doubleValue());
                invTransaction.setUnitCost(unitCost.doubleValue());
                invTransaction.setTotalAmount(totalAmount);
            }

            double grQuantity = dto.getQuantity();
            String grUnit = dto.getUnit();
            Long grItemId = dto.getItemId();

            // Hang hoa trong lenh nhap
            ItemDTO grItemDTO = itemDTOByMap.get(grItemId);
            Map<String, Double> grItemExchangeByMap = UnitConverter.convertAll(grItemDTO, grUnit, grQuantity);
            double baseGrQuantity = grItemExchangeByMap.getOrDefault(grItemDTO.getUnit(), 0.0);

            // Hang hoa cu
            double baseOldQuantity = 0.0;
            ItemDTO oldItemDTO = itemDTOByMap.get(oldItemId);
            if (oldQuantity > 0 && ObjectUtils.isNotEmpty(oldItemDTO)) {
                Map<String, Double> oldItemExchangeByMap = UnitConverter.convertAll(oldItemDTO, oldUnit, oldQuantity);
                baseOldQuantity = oldItemExchangeByMap.getOrDefault(oldItemDTO.getUnit(), 0.0);
            }

            // Hang hoa moi
            double baseNewQuantity = 0.0;
            if (ObjectUtils.isNotEmpty(itemDTO.getId())) {
                Map<String, Double> newItemExchangeByMap = UnitConverter.convertAll(itemDTO, dto.getUnit(), quantity.doubleValue());
                baseNewQuantity = newItemExchangeByMap.getOrDefault(itemDTO.getUnit(), 0.0);
            }

            // Xu ly Update Quantity cho Lenh nhap kho GR
            ValidateUtils.validateAndUpdateQuantity(
                    showError,
                    infoMessages,
                    id,
                    code,
                    baseNewQuantity,
                    baseOldQuantity,
                    baseGrQuantity,
                    quantityUsedInGRByMap,
                    updateGRByMap,
                    ValidationCode.transaction_validate_check_value_gr_quantity_exceed
            );

            // Kiem tra lai cho chac chan
            if (ObjectUtils.isEmpty(invTransaction.getItemCode())) {
                handleInfoMessages(
                        showError, infoMessages, id, "item",
                        ValidationCode.inv_header_validate_required_item_id
                );
            }

            existTransactionByMap.put(dto.getCode(), invTransaction);
        }

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            response.setError(true);
            response.setInfoMessages(infoMessages);
            return response;
        }

        // Tinh tong
        BigDecimal invTotalAmount = getTotalAmount(existTransactionByMap.values().stream().toList());
        invHeader.setTotalAmount(invTotalAmount.doubleValue());

        // Save
        invHeaderRepo.save(invHeader);
        invTransactionRepo.saveAll(existTransactionByMap.values());

        // Cap nhap da dung trong kho cua lenh GR Transaction
        if (ObjectUtils.isNotEmpty(updateGRByMap)) {
            Map<String, Double> convertedMap = UnitConverter.convertToBaseQuantity(updateGRByMap, itemBaseDTOByMap, itemDTOByMap);
            sharedGrTransactionAPI.updateQuantityInv(context.getCompanyId(), context.getRequester(), convertedMap);
        }

        return response;
    }

    /**
     * Luu danh sach Inv Transaction Xuat kho ban hang tu nguon SO
     */
    @Transactional
    public InfoResponse processSaveByDO(RequestContext context, Long invHeaderId, boolean showError, List<InvTransactionDoRequest> requests) {
        if (ObjectUtils.isEmpty(requests)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        InfoResponse response = InfoResponse.builder().error(false).build();
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        InvHeader invHeader = invHeaderRepo
                .findByCompanyIdAndId(context.getCompanyId(), invHeaderId)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, invHeaderId));

        // Chi cho phep thao tac voi Tao moi
        if (!Objects.equals(invHeader.getStatus(), STATUS_NEW)) {
            throw new BusinessException(ValidationCode.not_support_state);
        }

        Map<Long, InvTransactionDoRequest> headerRequestByMap = new HashMap<>();
        Map<Long, InvTransactionDoRequest> transactionRequestByMap = new HashMap<>();

        requests.forEach(request -> {
            if (ObjectUtils.isEmpty(request.getId())) {
                throw new BusinessException(ValidationCode.transaction_validate_not_blank_id);
            }
            if (ObjectUtils.isEmpty(request.getType())) {
                throw new BusinessException(ValidationCode.transaction_validate_not_blank_type);
            }

            if ("HEADER".equalsIgnoreCase(request.getType())) {
                headerRequestByMap.put(request.getId(), request);
            } else if ("ITEM".equalsIgnoreCase(request.getType())) {
                transactionRequestByMap.put(request.getId(), request);
            }
        });

        DoRequest soRequest = DoRequest
                .builder()
                .headerIds(headerRequestByMap.keySet())
                .transactionIds(transactionRequestByMap.keySet())
                .build();
        DoResponse soResponse = sharedDoTransactionAPI.getListBy(context.getCompanyId(), context.getRequester(), soRequest);

        List<DoTransactionDTO> allDTOs = Stream.of(
                        soResponse.getListByHeaderIds(),
                        soResponse.getListByTransactionIds()
                )
                .filter(CollectionUtils::isNotEmpty)
                .flatMap(Collection::stream)
                .toList();

        // List<ItemWarehouseHistory> itemWarehouseHistories = new ArrayList<>();
        // List<LotHistory> lotHistories = new ArrayList<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> deleteLotByTranIds = new HashSet<>();
        Set<String> doCodes = new HashSet<>();
        Map<String, ItemBaseDTO> itemBaseDTOByMap = new HashMap<>();

        for (DoTransactionDTO dto : allDTOs) {
            if (ObjectUtils.isNotEmpty(dto.getSiteId())) siteIds.add(dto.getSiteId());
            if (ObjectUtils.isNotEmpty(dto.getWarehouseId())) warehouseIds.add(dto.getWarehouseId());
            if (ObjectUtils.isNotEmpty(dto.getItemId())) itemIds.add(dto.getItemId());
            if (ObjectUtils.isNotEmpty(dto.getCode())) doCodes.add(dto.getCode());

            ItemBaseDTO itemBaseDTO = ItemBaseDTO.builder()
                    .itemId(dto.getItemId())
                    .unit(dto.getUnit())
                    .quantity(dto.getQuantity())
                    .build();
            itemBaseDTOByMap.put(dto.getCode(), itemBaseDTO);
        }

        // Lay du lieu ItemDTO
        Map<Long, ItemDTO> itemDTOByMap = itemCacheService.getMapDTOByIds(context, null);

        // Du lieu hien tai
        Set<Long> invTransactionIds = new HashSet<>();
        Map<String, InvTransaction> existTransactionByMap = new HashMap<>();
        invTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), invHeaderId).forEach(transaction -> {
            Long id = transaction.getId();
            if (ObjectUtils.isNotEmpty(id)) {
                invTransactionIds.add(id);
            }

            String refCode = transaction.getRefCode();
            String key = StringUtils.buildMultiKey(invHeaderId, refCode);
            existTransactionByMap.put(key, transaction);
        });

        Map<String, Double> quantityUsedInDOByMap = new HashMap<>();
        invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), doCodes, invHeader.getId())
                .forEach(transaction -> {
                    String refCode = transaction.getRefCode();
                    Long itemId = transaction.getItemId();

                    ItemDTO itemDTO = itemDTOByMap.getOrDefault(itemId, new ItemDTO());

                    // Quy doi so luong
                    Double baseQuantity = transaction.getQuantity();
                    if (!Objects.equals(itemDTO.getUnit(), transaction.getUnit())) {
                        Map<String, Double> itemExchangeByMap = UnitConverter.convertAll(itemDTO, transaction.getUnit(), transaction.getQuantity());
                        baseQuantity = itemExchangeByMap.get(itemDTO.getUnit());

                        // Kiem tra du lieu quy doi
                        if (baseQuantity == null || baseQuantity == 0) {
                            handleInfoMessages(
                                    showError, infoMessages, transaction.getId(), "quantity",
                                    ValidationCode.transaction_validate_not_found_quantity_exchange
                            );
                            return;
                        }
                    }

                    if (ObjectUtils.isNotEmpty(refCode)) {
                        quantityUsedInDOByMap.merge(refCode, baseQuantity, Double::sum);
                    }
                });

        // Map du lieu voi Item Warehouse
        Map<String, ItemWarehouse> itemWarehouseByMap = itemWarehouseRepo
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
        List<LotMasterDTO> lotMasterDTOs = lotMasterRepo.getLotMasterDTOsBy(context.getCompanyId(), Set.of(-1L), itemIds, siteIds, warehouseIds, 1).toList();

        // Lay thong tin So kha dung cua Lot dang Pick
        Map<Long, Double> lotAvailableByMap = lotTransactionRepo.getPickByTransactionsRaw(context.getCompanyId(), invTransactionIds)
                .stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (Double) row[1]
                ));

        // Du lieu cap nhap sang ben Lenh xuat kho
        Map<String, Double> updateDOByMap = new HashMap<>();

        // Xu ly lay ra nhung thang chua co de them moi
        for (DoTransactionDTO dto : allDTOs) {
            Long id = dto.getId();
            String code = dto.getCode();
            Long itemId = dto.getItemId();
            Long siteId = dto.getSiteId();
            Long warehouseId = dto.getWarehouseId();

            String key = StringUtils.buildMultiKey(invHeaderId, code);

            InvTransactionDoRequest req = headerRequestByMap.getOrDefault(dto.getSoHeaderId(),
                    transactionRequestByMap.getOrDefault(dto.getId(), new InvTransactionDoRequest()));

            String oldUnit = null;
            Long oldItemId = null;
            double oldQuantity = 0D;

            BigDecimal quantity = BigDecimal.valueOf(ObjectUtils.isNotEmpty(req.getQuantity()) ? req.getQuantity() : dto.getQuantity());
            BigDecimal unitCost = ObjectUtils.isNotEmpty(req.getUnitCost()) ? BigDecimal.valueOf(req.getUnitCost()) : dto.getUnitCost();
            BigDecimal totalAmount = quantity.multiply(unitCost);

            InvTransaction invTransaction = existTransactionByMap.get(key);
            ItemDTO itemDTO = itemDTOByMap.getOrDefault(itemId, new ItemDTO());

            if (ObjectUtils.isEmpty(itemDTO.getId())) {
                handleInfoMessages(
                        showError, infoMessages, id, "item",
                        ValidationCode.item_not_found_or_inactive
                );
            }

            if (ObjectUtils.isEmpty(invTransaction)) {
                String invCode = generateCode(context, invHeader);

                invTransaction = InvTransaction.build(
                        context, invHeader, dto, itemDTO.getCode(),
                        quantity, unitCost, totalAmount, invCode
                );

                // Validate transaction
                validateConfirm(showError, infoMessages, invTransaction);
            } else {
                if (quantity.doubleValue() == invTransaction.getQuantity()
                        && unitCost.doubleValue() != invTransaction.getUnitCost()) {
                    continue;
                }
                oldItemId = invTransaction.getItemId();
                oldUnit = invTransaction.getUnit();
                oldQuantity = invTransaction.getQuantity();
                invTransaction.setQuantity(quantity.doubleValue());
                invTransaction.setUnitCost(unitCost.doubleValue());
                invTransaction.setTotalAmount(totalAmount);

                // Xoa du lieu Lot Transaction cu neu co
                deleteLotByTranIds.add(invTransaction.getId());
            }

            // Cap nhap du lieu giao dich
            existTransactionByMap.put(key, invTransaction);

            Double baseQuantity = quantity.doubleValue();
            // String baseUnit = dto.getUnit();
            if (ObjectUtils.isNotEmpty(dto.getUnit())
                    && ObjectUtils.isNotEmpty(itemDTO.getUnit())
                    && !Objects.equals(dto.getUnit(), itemDTO.getUnit())
            ) {
                baseQuantity = itemExchangeService.convertQuantity(context, dto.getItemId(), dto.getUnit(), itemDTO.getUnit(), dto.getQuantity());
                // baseUnit = itemResponse.getUnit();

                if (ObjectUtils.isEmpty(baseQuantity) || baseQuantity <= 0) {
                    handleInfoMessages(
                            showError, infoMessages, id, "quantity",
                            ValidationCode.request_invalid
                    );
                }
            }

            String doUnit = dto.getUnit();
            double doQuantity = dto.getQuantity();
            Long doItemId = dto.getItemId();

            // Hang hoa trong lenh nhap
            ItemDTO doItemDTO = itemDTOByMap.get(doItemId);
            Map<String, Double> doItemExchangeByMap = UnitConverter.convertAll(doItemDTO, doUnit, doQuantity);
            double baseDoQuantity = doItemExchangeByMap.getOrDefault(doItemDTO.getUnit(), 0.0);

            // Hang hoa cu
            double baseOldQuantity = 0.0;
            ItemDTO oldItemDTO = itemDTOByMap.get(oldItemId);
            if (oldQuantity > 0 && ObjectUtils.isNotEmpty(oldItemDTO)) {
                Map<String, Double> oldItemExchangeByMap = UnitConverter.convertAll(oldItemDTO, oldUnit, oldQuantity);
                baseOldQuantity = oldItemExchangeByMap.getOrDefault(oldItemDTO.getUnit(), 0.0);
            }

            // Hang hoa moi
            double baseNewQuantity = 0.0;
            if (ObjectUtils.isNotEmpty(itemDTO.getId())) {
                Map<String, Double> newItemExchangeByMap = UnitConverter.convertAll(itemDTO, dto.getUnit(), quantity.doubleValue());
                baseNewQuantity = newItemExchangeByMap.getOrDefault(itemDTO.getUnit(), 0.0);
            }

            // Xu ly Update Quantity cho Lenh xuat kho DO
            ValidateUtils.validateAndUpdateQuantity(
                    showError,
                    infoMessages,
                    id,
                    code,
                    baseNewQuantity,
                    baseOldQuantity,
                    baseDoQuantity,
                    quantityUsedInDOByMap,
                    updateDOByMap,
                    ValidationCode.transaction_validate_check_value_do_quantity_exceed
            );

            // Cap nhap so luong kho
            /*itemWarehouseService.updateWarehouseQuantity(
                    context, showError, infoMessages, itemWarehouseByMap, invTransaction.getId(),
                    baseUnit, dto.getItemId(), dto.getSiteId(), dto.getWarehouseId(),
                    baseQuantity, oldQuantity,
                    itemWarehouseHistories
            );*/

            // Cap nhap so luong Lot
            double remainQuantity = lotService.processUpdateLot(
                    context, showError, infoMessages, invTransaction.getId(), itemId, siteId, warehouseId, itemDTO.getPricingMethod(),
                    baseQuantity, invHeader, invTransaction, lotMasterDTOs,
                    lotTransactions, lotAvailableByMap, itemSiteByMap
            );

            if (remainQuantity > 0) {
                handleInfoMessages(
                        showError, infoMessages, id, "remainQuantity",
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity
                );
            }
        }

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            response.setError(true);
            response.setInfoMessages(infoMessages);
            return response;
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
        // lotMasterRepo.saveAll(lotMasters);
        // Save List Lot History
        /*if (ObjectUtils.isNotEmpty(lotHistories)) {
            lotHistoryRepo.saveAll(lotHistories);
        }*/
        // Save List Lot Transaction
        if (ObjectUtils.isNotEmpty(lotTransactions)) {
            lotTransactionRepo.saveAll(lotTransactions);
        }
        // Save List Item Warehouse
        itemWarehouseRepo.saveAll(itemWarehouseByMap.values());
        // Save List Item Warehouse History
        /*if (ObjectUtils.isNotEmpty(itemWarehouseHistories)) {
            itemWarehouseHistoryRepo.saveAll(itemWarehouseHistories);
        }*/
        // Save List Inv Transaction
        invTransactionRepo.saveAll(existTransactionByMap.values());

        // Cap nhap da xuat trong kho cua lenh DO Transaction
        if (ObjectUtils.isNotEmpty(updateDOByMap)) {
            Map<String, Double> convertedMap = UnitConverter.convertToBaseQuantity(updateDOByMap, itemBaseDTOByMap, itemDTOByMap);
            sharedDoTransactionAPI.updateQuantityInv(context.getCompanyId(), context.getRequester(), convertedMap);
        }

        return response;
    }

    /*@Transactional
    public void createList(RequestContext context, InvHeader invHeader, List<InvTransactionDTO> transactionRequests) {
        if (ObjectUtils.isEmpty(invHeader)) {
            throw new BusinessException(ValidationCode.item_transaction_inv_header_required);
        }
        if (ObjectUtils.isEmpty(transactionRequests)) {
            return;
        }

        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        for (InvTransactionDTO request : transactionRequests) {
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
                    throw new BusinessException(ValidationCode.lot_inv_header_not_found);
                }
            }

            Item item = itemByMap.get(request.getItemId());
            if (ObjectUtils.isEmpty(item)) {
                throw new BusinessException(ValidationCode.item_not_found_or_inactive);
            }

            invTransactions.add(InvTransaction.of(context, request, item));
        });

        if (ObjectUtils.isNotEmpty(invTransactions)) {
            invTransactionRepo.saveAll(invTransactions);
        }
    }*/

    /**
     * Tao danh sach Item Transaction tu nguon PO
     */
    /*@Transactional
    public void createList(RequestContext context, InvHeader invHeader) {
        if (ObjectUtils.isEmpty(invHeader)) {
            throw new BusinessException(ValidationCode.item_transaction_inv_header_required);
        }
        if (ObjectUtils.isEmpty(invHeader.getRefCode())) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_ref_code);
        }

        List<GrTransactionDTO> grTransactionDTOs = sharedGrTransactionAPI.getByHeaderCode(context.getCompanyId(), context.getRequester(), invHeader.getRefCode());
        if (ObjectUtils.isEmpty(grTransactionDTOs)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }

        Set<Long> itemIds = grTransactionDTOs.stream().map(GrTransactionDTO::getItemId).collect(Collectors.toSet());
        Map<Long, Item> itemByMap = getItemService().findByIds(context, itemIds).collect(Collectors.toMap(Item::getId, item -> item));

        BigDecimal invTotalAmount = BigDecimal.ZERO;
        List<InvTransaction> invTransactions = new ArrayList<>();

        for (GrTransactionDTO dto : grTransactionDTOs) {
            Item item = itemByMap.getOrDefault(dto.getItemId(), new Item());

            BigDecimal quantity = BigDecimal.valueOf(dto.getQuantity() == null ? 0.0 : dto.getQuantity());
            BigDecimal unitCost = dto.getUnitCost() == null ? BigDecimal.ZERO : dto.getUnitCost();
            BigDecimal totalAmount = quantity.multiply(unitCost);

            invTotalAmount = invTotalAmount.add(totalAmount);

            // Tao code
            String code = generateCode(context, invHeader);

            InvTransaction invTransaction = InvTransaction.build(
                    context, invHeader, dto, item.getCode(),
                    quantity, unitCost, totalAmount, code
            );

            // Validate transaction
            validate(invTransaction);

            invTransactions.add(invTransaction);
        }

        invHeader.setTotalAmount(invTotalAmount.doubleValue());
        invTransactionRepo.saveAll(invTransactions);
    }*/
    @Transactional
    public void saveAll(List<InvTransaction> transactions) {
        invTransactionRepo.saveAll(transactions);
    }

    @Transactional
    public InvTransaction disable(RequestContext context, Long id) {
        return changeStatus(context, id, ENTITY_INACTIVE);
    }

    @Transactional
    public InvTransaction changeStatus(RequestContext context, Long id, Integer status) {
        InvTransaction itemTransaction = findById(context, id);
        itemTransaction.changeStatus(context, status);
        return itemTransaction;
    }

    @Transactional
    public InvTransaction enable(RequestContext context, Long id) {
        return changeStatus(context, id, ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public InvTransaction findById(RequestContext context, Long id) {
        return invTransactionRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvTransaction.class, id));
    }

    @Transactional(readOnly = true)
    public InvTransactionResponse getById(RequestContext context, Long id) {
        InvTransaction invTransaction = invTransactionRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvTransaction.class, id));

        List<InvAccounting> accounts = invAccountingService.findByItemTransaction(context, invTransaction);
        InvHeader header = getInvHeaderService().findById(context, invTransaction.getInvHeaderId());
        List<PickItem> transactions = null;
        if (header.getTransaction().equals("GI")) {
            // Get pick item if so
            transactions = lotTransactionRepo.findReservedByItemAndWarehouse(context.getCompanyId(), invTransaction.getId(), invTransaction.getItemId(), invTransaction.getWarehouseId());
        }

        return InvTransactionResponse.of(invTransaction, accounts, transactions);
    }

    @Transactional
    public void deleteBy(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        Set<Long> invHeaderIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> deleteLotByTranIds = new HashSet<>();
        Set<Long> deleteAccByTranIds = new HashSet<>();
        boolean updateItemWarehouse = false;

        List<InvTransactionDTO> existDTOs = invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), ids).toList();

        if (ObjectUtils.isEmpty(existDTOs)) {
            throw new BusinessException(ValidationCode.not_found_data_delete);
        }

        existDTOs.forEach(dto -> {
            // Chi cho phep thao tac voi Tao moi
            if (!Objects.equals(STATUS_NEW, dto.getHeaderStatus())) {
                throw new BusinessException(ValidationCode.not_support_state);
            }
            Optional.ofNullable(dto.getInvHeaderId()).ifPresent(invHeaderIds::add);
            Optional.ofNullable(dto.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(dto.getWarehouseId()).ifPresent(warehouseIds::add);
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
        Map<String, ItemWarehouse> itemWarehouseByMap = itemWarehouseRepo
                .getItemWareHouseBy(context.getCompanyId(), siteIds, warehouseIds, itemIds)
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));

        // Xu ly khoi phuc so luong ton kho Khi xoa du lieu Xuat
        for (InvTransactionDTO dto : existDTOs) {
            if (Objects.equals(TransactionType.GI.name(), dto.getTransaction())) {
                if (!Objects.equals(dto.getUnit(), dto.getUnitBase())) {
                    Double baseQuantity = itemExchangeService.convertQuantity(context, dto.getItemId(), dto.getUnit(), dto.getUnitBase(), dto.getQuantity());
                    dto.setUnit(dto.getUnitBase());
                    dto.setQuantity(baseQuantity);
                }
                String itemWarehouseKey = StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId());
                ItemWarehouse itemWarehouse = itemWarehouseByMap.get(itemWarehouseKey);
                if (ObjectUtils.isEmpty(itemWarehouse)) {
                    throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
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
            else if (Objects.equals(TransactionType.GR.name(), dto.getTransaction())) {
                deleteAccByTranIds.add(dto.getId());
            }

            // Xu ly hoan lai so tien Tong von hoa
            InvHeader invHeader = invHeaderByMap.get(dto.getInvHeaderId());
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
            invAccountingRepo.deleteByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), deleteAccByTranIds);
        }

        // Cap nhat lai tong so von hoa
        if (!invHeaderByMap.isEmpty()) {
            invHeaderRepo.saveAll(invHeaderByMap.values());
        }

        // Xoa du lieu Transaction
        invTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), ids);
    }

    @Transactional(readOnly = true)
    public Map<Long, InvTransactionDTO> getMapDTOByIds(RequestContext context, Set<Long> ids) {
        return invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), ids)
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(InvTransactionDTO::getId, Function.identity(), (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public Map<Long, InvTransactionDTO> getMapDTOByIds(RequestContext context, Long invHeader, Set<Long> ignoreIds) {
        return invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), invHeader, ignoreIds)
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(InvTransactionDTO::getId, Function.identity(), (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public List<ItemTransactionResponse> findByInvHeader(RequestContext context, Long invHeader) {
        return invTransactionRepo.getByInvHeader(context.getCompanyId(), invHeader).toList();
    }

    @Transactional(readOnly = true)
    public Map<Long, List<ItemTransactionResponse>> getByHeaders(RequestContext context, Set<Long> invHeaders) {
        return invTransactionRepo.getByHeaders(context.getCompanyId(), invHeaders).collect(Collectors.groupingBy(ItemTransactionResponse::getInvHeaderId));
    }


    @Transactional(readOnly = true)
    public List<InvTransaction> findByItemId(RequestContext context, Long itemId) {
        return invTransactionRepo.findByCompanyIdAndItemId(context.getCompanyId(), itemId);
    }

    @Transactional(readOnly = true)
    public List<InvTransaction> findByState(RequestContext context, String state) {
        return invTransactionRepo.findByCompanyIdAndState(context.getCompanyId(), state);
    }

    @Transactional(readOnly = true)
    public Page<InvTransaction> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return invTransactionRepo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransactionResponse> getAllByInvHeader(RequestContext context, Long invHeader, BasicSearch search, Pageable pageable) {
        return invTransactionRepo.findByCompanyIdAndInvHeader(context.getCompanyId(), invHeader, search.getKeyword(), search.getStatus(), pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransactionResponse> getAllByInvHeaderForView(RequestContext context, Long invHeader, String keyword, Integer status, Pageable pageable) {
        return invTransactionRepo.findByCompanyIdAndInvHeader(context.getCompanyId(), invHeader, keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<InvTransaction> getAllByItemId(RequestContext context, Long itemId, String keyword, Integer status, Pageable pageable) {
        return invTransactionRepo.findByCompanyIdAndItemId(context.getCompanyId(), itemId, keyword, status, pageable);
    }

    private void validate(InvTransactionDTO dto) {
        validateBase(
                dto.getInvHeaderId(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId()
        );
    }

    private void validateConfirm(
            boolean showError, Map<Long, List<InfoMessageDTO>> infoMessages,
            InvTransaction entity
    ) {
        Long id = entity.getId();

        if (ObjectUtils.isEmpty(entity.getItemId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "item",
                    ValidationCode.inv_header_validate_required_item_id
            );
        }
        if (ObjectUtils.isEmpty(entity.getSiteId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "site",
                    ValidationCode.inv_header_validate_required_site_id
            );
        }
        if (ObjectUtils.isEmpty(entity.getWarehouseId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "warehouse",
                    ValidationCode.inv_header_validate_required_warehouse_id
            );
        }
    }

    private void validate(InvTransaction entity) {
        if (ObjectUtils.isEmpty(entity.getItemCode())) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_item_id);
        }
        validateBase(
                entity.getInvHeaderId(),
                entity.getItemId(),
                entity.getSiteId(),
                entity.getWarehouseId()
        );
    }

    private void validateBase(Object invHeaderId, Object itemId, Object siteId, Object warehouseId) {
        if (ObjectUtils.isEmpty(invHeaderId)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_inv_header_id);
        }
        if (ObjectUtils.isEmpty(itemId)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_item_id);
        }
        if (ObjectUtils.isEmpty(siteId)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_site_id);
        }
        if (ObjectUtils.isEmpty(warehouseId)) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_warehouse_id);
        }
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
        if (PricingMethod.FEFO.name().equalsIgnoreCase(pricingMethod)) {
            return Comparator.comparing(
                    LotMaster::getExpiredDate,
                    Comparator.nullsLast(Comparator.naturalOrder())
            );
        }
        return (a, b) -> 0; // comparator "noop" - khong thay doi thu tu
    }

    public String generateCode(RequestContext context, InvHeader entity) {
        return supportService.generateCode(
                context,
                EntityType.inv_transaction,
                Map.of("INV_HEADER", entity.getCode())
        );
    }

}
