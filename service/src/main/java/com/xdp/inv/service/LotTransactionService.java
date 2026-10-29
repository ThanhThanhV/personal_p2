package com.xdp.inv.service;

import com.xdp.inv.dto.request.LotTransactionRequest;
import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotHistoryRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.Symbol;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransferType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Service
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotTransactionService {

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final InvHeaderRepo invHeaderRepo;
    final LotTransactionRepo lotTransactionRepo;
    final LotTransactionCustomRepo customRepo;

    final InvHeaderService invHeaderService;
    final InvAuditService invAuditService;
    final ItemService itemService;
    final LotService lotService;
    final SiteService siteService;
    final WarehouseService warehouseService;
    final CalculationHandlerFactory calculationHandlerFactory;
    final TenantManager tenantManager;
    final LotHistoryRepo lotHistoryRepo;
    final SiteClient siteClient;
    final WarehouseClient warehouseClient;
    final ItemClient itemClient;
    final WarehouseLocationService warehouseLocationService;

    @Autowired
    public LotTransactionService(InvHeaderRepo invHeaderRepo,
                                 LotTransactionRepo lotTransactionRepo,
                                 LotTransactionCustomRepo customRepo,
                                 InvHeaderService invHeaderService,
                                 InvAuditService invAuditService,
                                 ItemService itemService,
                                 LotService lotService,
                                 SiteService siteService,
                                 WarehouseService warehouseService,
                                 CalculationHandlerFactory calculationHandlerFactory,
                                 TenantManager tenantManager,
                                 LotHistoryRepo lotHistoryRepo,
                                 SiteClient siteClient, WarehouseClient warehouseClient,
                                 ItemClient itemClient,
                                 WarehouseLocationService warehouseLocationService
    ) {
        this.invHeaderRepo = invHeaderRepo;
        this.lotTransactionRepo = lotTransactionRepo;
        this.customRepo = customRepo;
        this.invHeaderService = invHeaderService;
        this.invAuditService = invAuditService;
        this.itemService = itemService;
        this.lotService = lotService;
        this.siteService = siteService;
        this.warehouseService = warehouseService;
        this.calculationHandlerFactory = calculationHandlerFactory;
        this.tenantManager = tenantManager;
        this.lotHistoryRepo = lotHistoryRepo;
        this.siteClient = siteClient;
        this.warehouseClient = warehouseClient;
        this.itemClient = itemClient;
        this.warehouseLocationService = warehouseLocationService;
    }

    @Transactional(readOnly = true)
    public List<LotHistoryDTO> getLotLineage(RequestContext context, String lotCode) {
        LotMaster lotMaster = lotService.getLotByCode(context, lotCode);
        List<LotHistory> lineageList = lotHistoryRepo.findLotLineage(context.getCompanyId(), lotMaster.getCode());
        if (ObjectUtils.isEmpty(lineageList)) {
            return Collections.emptyList();
        }
        return lineageList.stream()
                .map(entity -> MapperUtils.copy(entity, new LotHistoryDTO()))
                .collect(Collectors.toList());
    }

    @Transactional
    public Map<String, Object> testCalculate(RequestContext context, Long invHeaderId) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        invHeaderService.validateApprovalPostingAccounts(
                context,
                MapperUtils.copy(invHeader, new InvHeaderDTO()),
                "LotTransactionService.testCalculate"
        );
        return calculationHandlerFactory.calculate(context, invHeader.getTransaction(), invHeader.getStatus(),
                InvHeaderWriter.toDTO(invHeader, false), true);
    }

    public Page<LotTransactionDTO> search(RequestContext context, LotTransactionSearch search, Pageable pageable) {
        Page<LotTransactionDTO> page = customRepo.search(context, search, pageable);
        if (page != null && ObjectUtils.isNotEmpty(page.getContent())) {
            enrichLotTransactionDTOs(context, page.getContent());
        }
        return page;
    }

    private void enrichLotTransactionDTOs(RequestContext context, List<LotTransactionDTO> list) {
        if (ObjectUtils.isEmpty(list)) {
            return;
        }

        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();

        list.forEach(dto -> {
            if (StringUtils.isNotEmpty(dto.getSiteCode())) {
                siteCodes.add(dto.getSiteCode());
            }
            if (StringUtils.isNotEmpty(dto.getWarehouseCode())) {
                warehouseCodes.add(dto.getWarehouseCode());
            }
            if (StringUtils.isNotEmpty(dto.getLocationCode())) {
                locationCodes.add(dto.getLocationCode());
            }
            if (dto.getLotTransactionTransferDTO() != null) {
                LotTransactionTransferDTO transfer = dto.getLotTransactionTransferDTO();
                if (StringUtils.isNotEmpty(transfer.getSiteCode())) {
                    siteCodes.add(transfer.getSiteCode());
                }
                if (StringUtils.isNotEmpty(transfer.getWarehouseCode())) {
                    warehouseCodes.add(transfer.getWarehouseCode());
                }
                if (StringUtils.isNotEmpty(transfer.getLocationCode())) {
                    locationCodes.add(transfer.getLocationCode());
                }
            }
        });

        Map<String, SiteDTO> siteMap = new HashMap<>();
        if (ObjectUtils.isNotEmpty(siteCodes)) {
            siteMap.putAll(siteClient.getMapByCodes(context, siteCodes));
        }

        Map<String, WarehouseDTO> warehouseMap = new HashMap<>();
        if (ObjectUtils.isNotEmpty(warehouseCodes)) {
            warehouseMap.putAll(warehouseClient.getMapByCodes(context, warehouseCodes));
        }

        Map<String, WarehouseLocationDTO> locationMap = new HashMap<>();
        if (ObjectUtils.isNotEmpty(locationCodes)) {
            locationMap.putAll(warehouseLocationService.getByCodes(context, locationCodes));
        }

        list.forEach(dto -> {
            SiteDTO site = siteMap.get(dto.getSiteCode());
            if (site != null) {
                dto.setSiteName(site.getName());
            }
            WarehouseDTO wh = warehouseMap.get(dto.getWarehouseCode());
            if (wh != null) {
                dto.setWarehouseName(wh.getName());
            }
            WarehouseLocationDTO loc = locationMap.get(dto.getLocationCode());
            if (loc != null) {
                dto.setLocationName(loc.getName());
            }

            if (dto.getLotTransactionTransferDTO() != null) {
                LotTransactionTransferDTO transfer = dto.getLotTransactionTransferDTO();
                SiteDTO transferSite = siteMap.get(transfer.getSiteCode());
                if (transferSite != null) {
                    transfer.setSiteName(transferSite.getName());
                }
                WarehouseDTO transferWh = warehouseMap.get(transfer.getWarehouseCode());
                if (transferWh != null) {
                    transfer.setWarehouseName(transferWh.getName());
                }
                WarehouseLocationDTO transferLoc = locationMap.get(transfer.getLocationCode());
                if (transferLoc != null) {
                    transfer.setLocationName(transferLoc.getName());
                }
            }
        });
    }

    /*@Transactional
    public List<LotTransactionDTO> processSaveByAdjust(RequestContext context, Long invHeaderId, List<LotTransactionDTO> DTOs) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);

        List<LotTransactionDTO> resultDTOs = processSaveByAdjust(context, invHeader, DTOs);

        // Update Total Amount
        invHeaderService.updateTotalAmountByLotTrans(context, invHeader.getId());

        return resultDTOs;
    }*/

    public BigDecimal getPickQuantity(RequestContext context, Long invTransactionId) {
        return lotTransactionRepo.getPickByTransaction(context.getCompanyId(), invTransactionId);
    }

    public Map<String, Double> getPickQuantityByMap(RequestContext context, Set<Long> invTransactionIds) {
        return lotTransactionRepo.getPickByTransactionsRaw(context.getCompanyId(), invTransactionIds)
                .stream()
                .collect(Collectors.toMap(
                        row -> (String) row[0],
                        row -> (Double) row[1]
                ));
    }

    /*public List<LotTransactionDTO> processSaveByAdjust(RequestContext context, InvHeader invHeader, List<LotTransactionDTO> DTOs) {
        if (ObjectUtils.isEmpty(DTOs) || ObjectUtils.isEmpty(invHeader) || ObjectUtils.isEmpty(invHeader.getId())) {
            throw new BusinessException(ValidationCode.request_required);
        }

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ValidationCode.not_support_state);
        }

        // Thong tin kiem ke
        InvAudit invAudit = invAuditService.getByCode(context, invHeader.getRefCode());

        Set<String> itemCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        DTOs.forEach(dto -> {
            if (Objects.equals(ApplicationConstants.LotAction.ADJ.name(), invHeader.getTransaction())) {
                BigDecimal diffQty = Optional.ofNullable(dto.getDifferentQuantity()).orElse(BigDecimal.ZERO);

                ApplicationConstants.AdjustmentType.fromCode(invHeader.getTransaction()).ifPresent(type -> {
                    type.validate(diffQty);
                    dto.setAction(type.getCode());
                });
            }

            Optional.ofNullable(dto.getItemCode()).ifPresent(itemCodes::add);
            Optional.ofNullable(dto.getLotCode()).ifPresent(lotCodes::add);
        });

        // Du lieu Lot da ton tai trong he thong
        Set<String> existKey = new HashSet<>();
        Map<Long, LotTransactionDTO> existingByMap = new HashMap<>();

        lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), invHeader.getId())
                .forEach(existDTO -> {
                    String key = StringUtils.buildMultiKey(existDTO.getLotCode(), existDTO.getItemCode());
                    existKey.add(key);

                    existingByMap.put(existDTO.getId(), existDTO);
                });

        // Lay va xu lu danh sach Item
        Map<String, ItemDTO> itemByMap = itemClient.getMapByCodes(context, itemCodes);

        // Lay & xu ly danh sach Lot
        List<LotMaster> lotMasters;
        try (Stream<LotMaster> stream = lotService.findByCodes(context, lotCodes)) {
            lotMasters = stream.toList();
        }

        Map<String, LotMaster> lotByMap = lotMasters.stream()
                .collect(Collectors.toMap(
                        LotMaster::getCode,
                        Function.identity()
                ));

        // Lay locationCodes tu lot + locationCode hien tai
        Set<String> locationCodes = lotMasters.stream()
                .map(LotMaster::getLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // Query warehouse
        Map<String, Warehouse> warehouseByMap;
        try (Stream<Warehouse> warehouseStream = warehouseService.findWarehouseByCodes(context, locationCodes)) {
            warehouseByMap = warehouseStream.collect(Collectors.toMap(
                    Warehouse::getCode,
                    Function.identity()
            ));
        }

        DTOs.forEach(dto -> {
            dto.setNew(true);
            String key = StringUtils.buildMultiKey(dto.getLotCode(), dto.getItemCode());
            if (existKey.contains(key)) {
                throw new BusinessException(ValidationCode.exists_data);
            }

            dto.setInvHeaderId(invHeader.getId());
            dto.setTransCode(invHeader.getTransCode());
            dto.setSiteCode(invAudit.getSiteCode());
            dto.setWarehouseCode(invAudit.getWarehouseCode());
            dto.setQuantity(dto.getDifferentQuantity());

            ValidateUtils.checkExists(itemByMap, dto.getItemCode(), ValidationCode.item_not_found_or_inactive);

            // Lay lai thong tin Unit
            LotMaster lotMaster = lotByMap.get(dto.getLotCode());
            if (ObjectUtils.isEmpty(lotMaster)) {
                throw new BusinessException(ValidationCode.lot_not_found);
            }

            dto.setUnit(Optional.ofNullable(dto.getUnit()).orElse(lotMaster.getUnit()));
            dto.setUnitCost(Optional.ofNullable(dto.getUnitCost()).orElse(lotMaster.getUnitCost()));

            String locationCode = lotMaster.getLocationCode();
            dto.setLocationCode(locationCode);

            String locationType = lotMaster.getLocationType();
            if (ObjectUtils.isEmpty(locationType)) {
                Warehouse location = warehouseByMap.getOrDefault(locationCode, new Warehouse());
                locationType = location.getType();
            }
            dto.setLocationType(locationType);

            // Gan cac gia tri mac dinh
            LotTransactionDTO existDTO = existingByMap.get(dto.getId());
            if (ObjectUtils.isNotEmpty(existDTO)) {
                dto.setNew(false);
                dto.setVersion(existDTO.getVersion());
                dto.setCreateBy(existDTO.getCreateBy());
                dto.setUpdateBy(existDTO.getUpdateBy());
            }
        });

        // Tao ra 1 ket noi de chay cac Batch du lieu, khi co loi xay ra Rollback toan bo
        Connection connection = null;
        DataSource dataSource = null;
        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            dataSource = tenantManager.getCurrentDataSource();
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            // Xu ly luu tru du lieu
            log.info("---> LotTransactionService.processSave() ---> LotTransactionDTO ---> uid: {}, size: {}", context.getRequester(), DTOs.size());
            customRepo.processSaveAll(connection, context, DTOs);

            connection.commit();
        } catch (Exception e) {
            log.error("---> LotTransactionService.processSave() ---> Catch 1: {}", e.getMessage(), e);
            try {
                connection.rollback();
                throw new BusinessException("1997", e.getMessage());
            } catch (SQLException ex) {
                log.error("---> LotTransactionService.processSave() ---> Catch 2: {}", ex.getMessage(), ex);
                throw new RuntimeException(ex);
            }
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return DTOs;
    }*/

    /*@Deprecated
    @Transactional
    public List<LotTransactionDTO> processSaveByTransfer(RequestContext context, Long invHeaderId, LotTransactionTransferRequest transferRequest) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ValidationCode.not_support_state);
        }

        List<LotTransactionDTO> sourceDTOs = transferRequest.getLotTransactionDTOs();
        List<LotTransactionDTO> targetDTOs = new ArrayList<>();

        String siteCode = transferRequest.getSiteCode();
        String toSiteCode = transferRequest.getToSiteCode();

        String warehouseCode = transferRequest.getWarehouseCode();
        String toWarehouseCode = transferRequest.getToWarehouseCode();

        String locationCode = transferRequest.getToLocationCode();

        if (ObjectUtils.isEmpty(sourceDTOs)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        siteService.findByCode(context, siteCode);
        siteService.findByCode(context, toSiteCode);

        Set<String> itemCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        sourceDTOs.forEach(dto -> {
            Optional.ofNullable(dto.getItemCode()).ifPresent(itemCodes::add);
            Optional.ofNullable(dto.getLotCode()).ifPresent(lotCodes::add);
        });

        // Du lieu Lot da ton tai trong he thong
        Set<String> existKey = new HashSet<>();
        lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), invHeader.getId())
                .forEach(existDTO -> {
                    String key = StringUtils.buildMultiKey(
                            existDTO.getSiteCode(), existDTO.getWarehouseCode(),
                            existDTO.getLotCode(), existDTO.getItemCode()
                    );
                    existKey.add(key);
                });

        // Lay va xu lu danh sach Item
        Map<String, ItemDTO> itemByMap = itemClient.getMapByCodes(context, itemCodes);

        // Lay & xu ly danh sach Lot
        List<LotMaster> lotMasters;
        try (Stream<LotMaster> stream = lotService.findByCodes(context, lotCodes)) {
            lotMasters = stream.toList();
        }

        Map<String, LotMaster> lotByMap = lotMasters.stream()
                .collect(Collectors.toMap(
                        LotMaster::getCode,
                        Function.identity()
                ));

        if (lotByMap.size() != lotCodes.size()) {
            Set<String> notFoundLotCodes = new HashSet<>(lotCodes);
            notFoundLotCodes.removeAll(lotByMap.keySet());
            throw new BusinessException(ValidationCode.lot_not_found, notFoundLotCodes);
        }

        // Lay locationCodes tu lot + locationCode hien tai
        Set<String> locationCodes = lotMasters.stream()
                .map(LotMaster::getLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (ObjectUtils.isNotEmpty(locationCode)) {
            locationCodes.add(locationCode);
        }

        Set<String> warehouseCodes = Set.of(warehouseCode, toWarehouseCode);

        Set<String> allWarehouseCodes = new HashSet<>();
        allWarehouseCodes.addAll(warehouseCodes);
        allWarehouseCodes.addAll(locationCodes);

        // Query warehouse
        Map<String, Warehouse> warehouseByMap;
        try (Stream<Warehouse> warehouseStream = warehouseService.findWarehouseByCodes(context, allWarehouseCodes)) {
            warehouseByMap = warehouseStream.collect(Collectors.toMap(
                    Warehouse::getCode,
                    Function.identity()
            ));
        }

        if (allWarehouseCodes.size() != warehouseByMap.size()) {
            throw new BusinessException(ValidationCode.warehouse_validate_not_found);
        }

        sourceDTOs.forEach(sourceDTO -> {
            String transferCode = String.format("TRANSFER_%s", snowflakeId.nextId());

            sourceDTO.setNew(true);
            String key = StringUtils.buildMultiKey(
                    sourceDTO.getSiteCode(), sourceDTO.getWarehouseCode(),
                    sourceDTO.getLotCode(), sourceDTO.getItemCode()
            );
            if (existKey.contains(key)) {
                throw new BusinessException(ValidationCode.exists_data);
            }

            ValidateUtils.checkExists(itemByMap, sourceDTO.getItemCode(), ValidationCode.item_not_found_or_inactive);

            LotMaster lotMaster = lotByMap.get(sourceDTO.getLotCode());
            if (ObjectUtils.isEmpty(lotMaster)) {
                throw new BusinessException(ValidationCode.lot_not_found);
            }

            Warehouse sourceLocation = warehouseByMap.getOrDefault(lotMaster.getLocationCode(), new Warehouse());
            Warehouse targetLocation = warehouseByMap.getOrDefault(locationCode, new Warehouse());

            sourceDTO.setRefCode(transferCode);
            sourceDTO.setRefType(TransferType.SOURCE.getValue());
            sourceDTO.setInvHeaderId(invHeader.getId());
            sourceDTO.setTransCode(invHeader.getTransCode());
            sourceDTO.setSiteCode(siteCode);
            sourceDTO.setWarehouseCode(warehouseCode);
            sourceDTO.setLocationCode(lotMaster.getLocationCode());
            sourceDTO.setLocationType(sourceLocation.getType());
            sourceDTO.setAction(ApplicationConstants.TransactionType.INV_TRN.getValue());

            // Lay lai thong tin Unit
            sourceDTO.setUnit(Optional.ofNullable(sourceDTO.getUnit()).orElse(lotMaster.getUnit()));
            sourceDTO.setUnitCost(Optional.ofNullable(sourceDTO.getUnitCost()).orElse(lotMaster.getUnitCost()));
            sourceDTO.updateTotalAmount();

            LotTransactionDTO targetDTO = MapperUtils.copy(sourceDTO, new LotTransactionDTO());
            targetDTO.setRefType(TransferType.TARGET.getValue());
            targetDTO.setSiteCode(toSiteCode);
            targetDTO.setWarehouseCode(toWarehouseCode);
            if (ObjectUtils.isEmpty(locationCode)) {
                targetDTO.setLocationCode(toWarehouseCode);
                targetDTO.setLocationType(ApplicationConstants.WarehouseType.WAREHOUSE.getValue());
            } else {
                targetDTO.setLocationCode(locationCode);
                targetDTO.setLocationType(targetLocation.getType());
            }
            targetDTOs.add(targetDTO);
        });

        List<LotTransactionDTO> DTOs = new ArrayList<>(sourceDTOs);
        DTOs.addAll(targetDTOs);

        // Tao ra 1 ket noi de chay cac Batch du lieu, khi co loi xay ra Rollback toan bo
        Connection connection = null;
        DataSource dataSource = null;
        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            dataSource = tenantManager.getCurrentDataSource();

            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            // Xu ly luu tru du lieu
            log.info("---> LotTransactionService.processSave() ---> LotTransactionDTO ---> uid: {}, size: {}", context.getRequester(), DTOs.size());
            customRepo.processSaveAll(connection, context, DTOs);

            connection.commit();
        } catch (Exception e) {
            log.error("---> LotTransactionService.processSave() ---> Catch 1: {}", e.getMessage(), e);
            try {
                connection.rollback();
                throw new BusinessException("1997", e.getMessage());
            } catch (SQLException ex) {
                log.error("---> LotTransactionService.processSave() ---> Catch 2: {}", ex.getMessage(), ex);
                throw new RuntimeException(ex);
            }
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        // Cap nhap tong tien
        invHeaderService.updateTotalAmountByLotTrans(context, invHeaderId, TransferType.SOURCE.getValue(), Set.of(-1L));

        return DTOs;
    }*/

    @Transactional
    public InfoResponse processSave(RequestContext context, Long invHeaderId, LotTransactionRequest request) {
        if (ObjectUtils.isEmpty(request)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        boolean showError = request.isShowError();
        InfoResponse response = InfoResponse.builder().error(false).build();
        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ValidationCode.not_support_state);
        }

        Set<Long> deleteIds = request.getDeleteIds();
        List<LotTransactionDTO> DTOs = request.getTransactions();

        if (ObjectUtils.isEmpty(DTOs) && ObjectUtils.isEmpty(deleteIds)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        boolean hasDeletes = ObjectUtils.isNotEmpty(deleteIds) && !deleteIds.contains(-1L);
        if (ObjectUtils.isEmpty(DTOs)) {
            if (hasDeletes) {
                invHeaderService.calculateTotalAmountByLotTrans(context, invHeader, deleteIds);
                lotTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
                lotTransactionRepo.flush();
                invHeaderService.writeFinalHeader(context, invHeader);
            }
            return response;
        }

        Set<String> itemCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        DTOs.forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id < 0) {
                dto.setId(newId);
            }

            if (ObjectUtils.isNotEmpty(dto.getItemCode())) {
                itemCodes.add(dto.getItemCode());
            }

            if (ObjectUtils.isNotEmpty(dto.getLotCode())) {
                lotCodes.add(dto.getLotCode());
            }
        });

        // Thong tin kiem ke
        InvAudit invAudit = invAuditService.findByIdEntity(context, Long.parseLong(invHeader.getRefCode()));

        // Lay du lieu cu de cap nhap
        /*Map<String, LotTransaction> existTransactionByMap = new HashMap<>();
        lotTransactionRepo.getLotTransactionBy(context.getCompanyId(), invHeaderId, deleteIds)
                .forEach(entity -> {
                    String key = StringUtils.buildMultiKey(entity.getLotCode(), entity.getItemCode());
                    existTransactionByMap.put(key, entity);
                });*/

        Map<Long, LotTransaction> existTransactionByMap;
        try (Stream<LotTransaction> stream = lotTransactionRepo.getLotTransactionBy(context.getCompanyId(), invHeaderId, deleteIds)) {
            existTransactionByMap = stream.collect(Collectors.toMap(LotTransaction::getId, transaction -> transaction, (existing, replacement) -> existing));
        }

        // Lay va xu lu danh sach Item
        Map<String, Item> itemByMap;
        try (Stream<Item> stream = itemService.findItemByCodes(context, itemCodes)) {
            itemByMap = stream.collect(Collectors.toMap(Item::getCode, item -> item, (existing, replacement) -> existing));
        }

        // Lay va xu lu danh sach Lot
        Map<String, LotMaster> lotByMap;
        try (Stream<LotMaster> stream = lotService.findByCodes(context, lotCodes)) {
            lotByMap = stream.collect(Collectors.toMap(LotMaster::getCode, lot -> lot, (existing, replacement) -> existing));
        }

        List<LotTransaction> processEntities = new ArrayList<>();

        DTOs.forEach(dto -> {
            Long id = dto.getId();

            LotTransaction transaction = existTransactionByMap.get(id);
            if (ObjectUtils.isEmpty(transaction)) {
                Item item = itemByMap.get(dto.getItemCode());
                if (ObjectUtils.isEmpty(item)) {
                    handleInfoMessages(
                            showError, infoMessages, id, "item",
                            ValidationCode.item_not_found_or_inactive
                    );
                } else {
                    // Payload kiểm kê có thể chỉ gửi itemCode; luôn ghi ID chuẩn vào lot_transaction.
                    dto.setItemId(item.getId());
                    dto.setItemCode(item.getCode());
                }

                LotMaster lotMaster = lotByMap.get(dto.getLotCode());
                if (ObjectUtils.isEmpty(lotMaster)) {
                    handleInfoMessages(
                            showError, infoMessages, id, "lotMaster",
                            ValidationCode.lot_not_found
                    );
                } else {
                    dto.setLotCode(lotMaster.getCode());
                    dto.setUnit(Optional.ofNullable(dto.getUnit()).orElse(lotMaster.getUnit()));
                    dto.setUnitCost(Optional.ofNullable(dto.getUnitCost()).orElse(lotMaster.getUnitCost()));
                }

                dto.setAction(invHeader.getTransaction());
                dto.setInvHeaderId(invHeader.getId());
                dto.setTransCode(invHeader.getTransCode());
                dto.setSiteId(invAudit.getSiteId());
                dto.setWarehouseId(invAudit.getWarehouseId());
                dto.setQuantity(dto.getDifferentQuantity());
                transaction = LotTransaction.create(context, invHeader, dto);
            } else {
                transaction.setUnitCost(dto.getUnitCost());
                transaction.setUpdateBy(context.getRequester());
                transaction.setModifiedDate(Instant.now());
            }

            // Xac nhan 1 lan nua
            validateConfirm(showError, infoMessages, id, transaction);

            processEntities.add(transaction);

            // Cap nhap du lieu giao dich
            existTransactionByMap.put(transaction.getId(), transaction);
        });

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            response.setError(true);
            response.setInfoMessages(infoMessages);
            return response;
        }

        // Xu ly tong tien
        processTotalAmount(existTransactionByMap.values().stream().toList(), invHeader);

        // Xóa/sửa cùng request chỉ chốt header một lần; validation lỗi không xóa dở dữ liệu.
        if (hasDeletes) lotTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
        lotTransactionRepo.saveAll(processEntities);
        lotTransactionRepo.flush();
        invHeaderService.writeFinalHeader(context, invHeader);

        return response;
    }

    @Transactional
    public void deleteBy(RequestContext context, LotTransactionRequest request) {
        InvHeader invHeader = invHeaderService.findById(context, request.getInvHeaderId());

        String refType =
                (Objects.equals(ApplicationConstants.TransactionType.TRANSFER.getValue(), invHeader.getTransaction()))
                        ? ApplicationConstants.LotAction.TRANSFER.name()
                        : Symbol.HASHTAG.getValue();

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ValidationCode.not_support_state);
        }

        Set<Long> headerIds = ObjectUtils.isNotEmpty(invHeader.getId()) ? Set.of(invHeader.getId()) : Set.of(-1L);
        List<LotTransactionDTO> existDTOs = customRepo.getListBy(context, headerIds, refType, request.getIds());

        if (ObjectUtils.isEmpty(existDTOs)) {
            throw new BusinessException(ValidationCode.not_found_data_delete);
        }

        Set<Long> deleteIds = existDTOs.stream()
                .flatMap(dto -> {
                    Stream<Long> transferId = Optional.ofNullable(dto.getLotTransactionTransferDTO())
                            .map(LotTransactionTransferDTO::getId).stream();
                    return Stream.concat(Stream.of(dto.getId()), transferId);
                })
                .collect(Collectors.toSet());

        customRepo.deleteByIds(context, deleteIds);

        // Cap nhap tong tien
        String transferType = Objects.equals(refType, ApplicationConstants.LotAction.TRANSFER.name())
                ? TransferType.SOURCE.getValue()
                : Symbol.HASHTAG.getValue();
        invHeaderService.updateTotalAmountByLotTrans(context, invHeader.getId(), transferType, deleteIds);
    }

    private void processTotalAmount(List<LotTransaction> transactions, InvHeader header) {
        BigDecimal totalAmount = BigDecimal.ZERO;
        for (LotTransaction transaction : transactions) {
            BigDecimal unitCost = Optional.ofNullable(transaction.getUnitCost()).orElse(BigDecimal.ZERO);
            BigDecimal quantity = Optional.ofNullable(transaction.getQuantity()).orElse(BigDecimal.ZERO);
            totalAmount = totalAmount.add(unitCost.multiply(quantity));
        }
        header.setTotalAmount(totalAmount);

    }

    private void validateConfirm(
            boolean showError, Map<Long, List<InfoMessageDTO>> infoMessages,
            Long id, LotTransaction entity
    ) {
        if (ObjectUtils.isEmpty(entity.getItemId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "item",
                    ValidationCode.item_not_found_or_inactive
            );
        }
        if (ObjectUtils.isEmpty(entity.getSiteId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "site",
                    ValidationCode.lot_transaction_not_blank_site_code
            );
        }
        if (ObjectUtils.isEmpty(entity.getWarehouseId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "warehouse",
                    ValidationCode.lot_transaction_not_blank_warehouse_code
            );
        }
    }

}
