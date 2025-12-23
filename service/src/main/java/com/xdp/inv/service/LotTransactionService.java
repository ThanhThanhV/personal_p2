package com.xdp.inv.service;

import com.xdp.inv.dto.request.LotTransactionRequest;
import com.xdp.inv.dto.request.LotTransactionTransferRequest;
import com.xdp.inv.dto.response.LotAvailableResponse;
import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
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
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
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
                                 TenantManager tenantManager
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
    }

    @Transactional
    public Map<String, Object> testCalculate(RequestContext context, Long invHeaderId) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        return calculationHandlerFactory.calculate(context, invHeader.getTransaction(), invHeader.getStatus(), invHeader, true);
    }

    public Page<LotTransactionDTO> search(RequestContext context, LotTransactionSearch search, Pageable pageable) {
        return customRepo.search(context, search, pageable);
    }

    @Transactional
    public List<LotTransactionDTO> processSaveByAdjust(RequestContext context, Long invHeaderId, List<LotTransactionDTO> DTOs) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);

        List<LotTransactionDTO> resultDTOs = processSaveByAdjust(context, invHeader, DTOs);

        // Update Total Amount
        invHeaderService.updateTotalAmountByLotTrans(context, invHeader.getId());

        return resultDTOs;
    }

    public Double getPickQuantity(RequestContext context, Long invTransactionId) {
        return lotTransactionRepo.getPickByTransaction(context.getCompanyId(), invTransactionId);
    }

    public Map<Long, Double> getPickQuantityByMap(RequestContext context, Set<Long> invTransactionIds) {
        return lotTransactionRepo.getPickByTransactionsRaw(context.getCompanyId(), invTransactionIds)
                .stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (Double) row[1]
                ));
    }

    public List<LotTransactionDTO> processSaveByAdjust(RequestContext context, InvHeader invHeader, List<LotTransactionDTO> DTOs) {
        if (ObjectUtils.isEmpty(DTOs) || ObjectUtils.isEmpty(invHeader) || ObjectUtils.isEmpty(invHeader.getId())) {
            throw new BusinessException(ValidationCode.request_required);
        }

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ValidationCode.not_support_state);
        }

        // Thong tin kiem ke
        InvAudit invAudit = invAuditService.findByIdEntity(context, Long.parseLong(invHeader.getRefCode()));

        Set<Long> itemIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        DTOs.forEach(dto -> {
            if (Objects.equals(ApplicationConstants.LotAction.ADJ.name(), invHeader.getTransaction())) {
                BigDecimal diffQty = Optional.ofNullable(dto.getDifferentQuantity()).orElse(BigDecimal.ZERO);

                ApplicationConstants.AdjustmentType.fromCode(invHeader.getTransaction()).ifPresent(type -> {
                    type.validate(diffQty);
                    dto.setAction(type.getCode());
                });
            }

            Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(dto.getLotId()).ifPresent(lotIds::add);
        });

        // Du lieu Lot da ton tai trong he thong
        Set<String> existKey = new HashSet<>();
        Map<Long, LotTransactionDTO> existingByMap = new HashMap<>();

        lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), invHeader.getId())
                .forEach(existDTO -> {
                    String key = StringUtils.buildMultiKey(existDTO.getLotId(), existDTO.getItemId());
                    existKey.add(key);

                    existingByMap.put(existDTO.getId(), existDTO);
                });

        // Lay va xu lu danh sach Item
        Map<Long, Item> itemByMap = itemService.findByIds(context, itemIds).collect(Collectors.toMap(Item::getId, item -> item));

        // Lay va xu lu danh sach Lot
        Map<Long, LotMaster> lotByMap = lotService.findByIds(context, -1L, lotIds).collect(Collectors.toMap(LotMaster::getId, lot -> lot));

        DTOs.forEach(dto -> {
            dto.setNew(true);
            String key = StringUtils.buildMultiKey(dto.getLotId(), dto.getItemId());
            if (existKey.contains(key)) {
                throw new BusinessException(ValidationCode.exists_data);
            }

            dto.setInvHeaderId(invHeader.getId());
            dto.setTransCode(invHeader.getTransCode());
            dto.setSiteId(invAudit.getSiteId());
            dto.setWarehouseId(invAudit.getWarehouseId());
            dto.setQuantity(dto.getDifferentQuantity().doubleValue());

            ValidateUtils.checkExists(itemByMap, dto.getItemId(), ValidationCode.item_not_found_or_inactive);
            ValidateUtils.checkExists(lotByMap, dto.getLotId(), ValidationCode.lot_not_found);

            // Lay lai thong tin Unit
            LotMaster lotMaster = lotByMap.getOrDefault(dto.getLotId(), new LotMaster());
            dto.setUnit(Optional.ofNullable(dto.getUnit()).orElse(lotMaster.getUnit()));
            dto.setUnitCost(Optional.ofNullable(dto.getUnitCost()).orElse(lotMaster.getUnitCost()));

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
    }

    @Transactional
    public List<LotTransactionDTO> processSaveByTransfer(RequestContext context, Long invHeaderId, LotTransactionTransferRequest transferRequest) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ValidationCode.not_support_state);
        }

        List<LotTransactionDTO> sourceDTOs = transferRequest.getLotTransactionDTOs();
        List<LotTransactionDTO> targetDTOs = new ArrayList<>();

        Long siteId = transferRequest.getSiteId();
        Long toSiteId = transferRequest.getToSiteId();

        Long warehouseId = transferRequest.getWarehouseId();
        Long toWarehouseId = transferRequest.getToWarehouseId();

        Long locationId = transferRequest.getToLocationId();

        if (ObjectUtils.isEmpty(sourceDTOs)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        siteService.findById(context, siteId);
        siteService.findById(context, toSiteId);
        warehouseService.findById(context, warehouseId);
        warehouseService.findById(context, toWarehouseId);

        Set<Long> itemIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        sourceDTOs.forEach(dto -> {
            Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(dto.getLotId()).ifPresent(lotIds::add);
        });

        // Du lieu Lot da ton tai trong he thong
        Set<String> existKey = new HashSet<>();
        lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), invHeader.getId())
                .forEach(existDTO -> {
                    String key = StringUtils.buildMultiKey(
                            existDTO.getSiteId(), existDTO.getWarehouseId(),
                            existDTO.getLotId(), existDTO.getItemId()
                    );
                    existKey.add(key);
                });

        // Lay va xu lu danh sach Item
        Map<Long, Item> itemByMap = itemService.findByIds(context, itemIds).collect(Collectors.toMap(Item::getId, item -> item));

        // Lay va xu lu danh sach Lot
        Map<Long, LotMaster> lotByMap = lotService.findByIds(context, warehouseId, lotIds).collect(Collectors.toMap(LotMaster::getId, lot -> lot));
        if (ObjectUtils.isEmpty(lotByMap)) {
            throw new BusinessException(ValidationCode.lot_not_found);
        } else if (lotByMap.size() != lotIds.size()) {
            throw new BusinessException(ValidationCode.lot_not_found);
        }

        sourceDTOs.forEach(sourceDTO -> {
            String transferCode = String.format("TRANSFER_%s", snowflakeId.nextId());

            sourceDTO.setNew(true);
            String key = StringUtils.buildMultiKey(
                    sourceDTO.getSiteId(), sourceDTO.getWarehouseId(),
                    sourceDTO.getLotId(), sourceDTO.getItemId()
            );
            if (existKey.contains(key)) {
                throw new BusinessException(ValidationCode.exists_data);
            }

            ValidateUtils.checkExists(itemByMap, sourceDTO.getItemId(), ValidationCode.item_not_found_or_inactive);
            ValidateUtils.checkExists(lotByMap, sourceDTO.getLotId(), ValidationCode.lot_not_found);

            sourceDTO.setRefCode(transferCode);
            sourceDTO.setRefType(TransferType.SOURCE.getValue());
            sourceDTO.setInvHeaderId(invHeader.getId());
            sourceDTO.setTransCode(invHeader.getTransCode());
            sourceDTO.setSiteId(siteId);
            sourceDTO.setWarehouseId(warehouseId);
            sourceDTO.setLocationId(locationId);
            sourceDTO.setAction(ApplicationConstants.TransactionType.INV_TRN.getValue());

            // Lay lai thong tin Unit
            LotMaster lotMaster = lotByMap.getOrDefault(sourceDTO.getLotId(), new LotMaster());
            sourceDTO.setUnit(Optional.ofNullable(sourceDTO.getUnit()).orElse(lotMaster.getUnit()));
            sourceDTO.setUnitCost(Optional.ofNullable(sourceDTO.getUnitCost()).orElse(lotMaster.getUnitCost()));
            sourceDTO.updateTotalAmount();

            LotTransactionDTO targetDTO = MapperUtils.copy(sourceDTO, new LotTransactionDTO());
            targetDTO.setRefType(TransferType.TARGET.getValue());
            targetDTO.setSiteId(toSiteId);
            targetDTO.setWarehouseId(toWarehouseId);
            targetDTO.setLocationId(locationId);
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
        invHeaderRepo.updateTotalAmountByLotTrans(context.getCompanyId(), invHeaderId, TransferType.SOURCE.getValue(), Set.of(-1L));

        return DTOs;
    }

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

        if (ObjectUtils.isNotEmpty(deleteIds) && !deleteIds.contains(-1L)) {
            invHeaderService.calculateTotalAmountByLotTrans(context, invHeader, deleteIds);
            lotTransactionRepo.deleteByCompanyIdAndIdIn(context.getCompanyId(), deleteIds);
        }

        if (ObjectUtils.isEmpty(DTOs)) {
            return response;
        }

        Set<Long> itemIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        DTOs.forEach(dto -> {
            Long newId = SnowflakeId.getInstance().nextId();
            Long id = Optional.ofNullable(dto.getId()).orElse(newId);
            dto.setCheckId(id);
            if (id < 0) {
                dto.setId(newId);
            }

            if (ObjectUtils.isNotEmpty(dto.getItemId())) {
                itemIds.add(dto.getItemId());
            }

            if (ObjectUtils.isNotEmpty(dto.getLotId())) {
                lotIds.add(dto.getLotId());
            }
        });

        // Thong tin kiem ke
        InvAudit invAudit = invAuditService.findByIdEntity(context, Long.parseLong(invHeader.getRefCode()));

        // Lay du lieu cu de cap nhap
        /*Map<String, LotTransaction> existTransactionByMap = new HashMap<>();
        lotTransactionRepo.getLotTransactionBy(context.getCompanyId(), invHeaderId, deleteIds)
                .forEach(entity -> {
                    String key = StringUtils.buildMultiKey(entity.getLotId(), entity.getItemId());
                    existTransactionByMap.put(key, entity);
                });*/

        Map<Long, LotTransaction> existTransactionByMap = lotTransactionRepo.getLotTransactionBy(context.getCompanyId(), invHeaderId, deleteIds)
                .collect(Collectors.toMap(LotTransaction::getId, transaction -> transaction));

        // Lay va xu lu danh sach Item
        Map<Long, Item> itemByMap = itemService.findByIds(context, itemIds).collect(Collectors.toMap(Item::getId, item -> item));

        // Lay va xu lu danh sach Lot
        Map<Long, LotMaster> lotByMap = lotService.findByIds(context, -1L, lotIds).collect(Collectors.toMap(LotMaster::getId, lot -> lot));

        List<LotTransaction> processEntities = new ArrayList<>();

        DTOs.forEach(dto -> {
            Long id = dto.getId();

            LotTransaction transaction = existTransactionByMap.get(id);
            if (ObjectUtils.isEmpty(transaction)) {
                Item item = itemByMap.get(dto.getItemId());
                if (ObjectUtils.isEmpty(item)) {
                    handleInfoMessages(
                            showError, infoMessages, id, "item",
                            ValidationCode.item_not_found_or_inactive
                    );
                }

                LotMaster lotMaster = lotByMap.get(dto.getLotId());
                if (ObjectUtils.isEmpty(lotMaster)) {
                    handleInfoMessages(
                            showError, infoMessages, id, "lotMaster",
                            ValidationCode.lot_not_found
                    );
                } else {
                    dto.setLotId(lotMaster.getId());
                    dto.setLotCode(lotMaster.getCode());
                    dto.setUnit(Optional.ofNullable(dto.getUnit()).orElse(lotMaster.getUnit()));
                    dto.setUnitCost(Optional.ofNullable(dto.getUnitCost()).orElse(lotMaster.getUnitCost()));
                }

                dto.setAction(invHeader.getTransaction());
                dto.setInvHeaderId(invHeader.getId());
                dto.setTransCode(invHeader.getTransCode());
                dto.setSiteId(invAudit.getSiteId());
                dto.setWarehouseId(invAudit.getWarehouseId());
                dto.setQuantity(dto.getDifferentQuantity().doubleValue());
                transaction = LotTransaction.create(context, invHeader, dto);
            } else {
                transaction.setUnitCost(dto.getUnitCost());
                transaction.setUpdateBy(context.getRequester());
                transaction.setModifiedDate(new Date());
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

        lotTransactionRepo.saveAll(processEntities);

        return response;
    }

    @Transactional
    public void deleteBy(RequestContext context, LotTransactionRequest request) {
        InvHeader invHeader = invHeaderService.findById(context, request.getInvHeaderId());

        String refType =
                (Objects.equals(ApplicationConstants.TransactionType.TRN.getValue(), invHeader.getTransaction()))
                        ? ApplicationConstants.LotAction.TRANSFER.name()
                        : Symbol.HASHTAG.getValue();

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ValidationCode.not_support_state);
        }

        List<LotTransactionDTO> existDTOs = customRepo.getListBy(context, invHeader.getId(), refType, request.getIds());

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
        invHeaderRepo.updateTotalAmountByLotTrans(context.getCompanyId(), invHeader.getId(), transferType, deleteIds);
    }

    public void processTotalAmount(List<LotTransaction> transactions, InvHeader header) {
        double totalAmount = 0.0;
        for (LotTransaction transaction : transactions) {
            Double unitCost = Optional.ofNullable(transaction.getUnitCost()).orElse(0.0);
            Double quantity = Optional.ofNullable(transaction.getQuantity()).orElse(0.0);
            totalAmount += (unitCost * quantity);
        }
        header.setTotalAmount(totalAmount);

        invHeaderRepo.save(header);
    }

    private void validateConfirm(
            boolean showError, Map<Long, List<InfoMessageDTO>> infoMessages,
            Long id, LotTransaction entity
    ) {
        if (ObjectUtils.isEmpty(entity.getSiteId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "site",
                    ValidationCode.lot_transaction_not_blank_site_id
            );
        }
        if (ObjectUtils.isEmpty(entity.getWarehouseId())) {
            handleInfoMessages(
                    showError, infoMessages, id, "warehouse",
                    ValidationCode.lot_transaction_not_blank_warehouse_id
            );
        }
    }

    @Transactional(readOnly = true)
    public LotAvailableResponse getAvailableByMap(RequestContext context, Set<Long> invTransactionIds) {
        List<LotTransactionDTO> lotTransactions =
                lotTransactionRepo.findLotTransactions(context.getCompanyId(), invTransactionIds);

        // Dung 1 stream duy nhat de build 2 map cung luc
        Map<Long, Double> lotAvailableByMap = new ConcurrentHashMap<>();
        Map<String, Double> lotAvailableKeyByMap = new ConcurrentHashMap<>();

        lotTransactions.parallelStream().forEach(lt -> {
            // Tong theo lotId
            lotAvailableByMap.merge(lt.getLotId(), lt.getQuantity(), Double::sum);

            // Tong theo Key: unit#itemId#siteId#warehouseId
            String key = StringUtils.buildMultiKey(lt.getUnit(), lt.getItemId(), lt.getSiteId(), lt.getWarehouseId());
            lotAvailableKeyByMap.merge(key, lt.getQuantity(), Double::sum);
        });

        return LotAvailableResponse.builder()
                .lotAvailableByMap(lotAvailableByMap)
                .lotAvailableKeyByMap(lotAvailableKeyByMap)
                .build();
    }

    @Transactional(readOnly = true)
    public Map<Long, Double> getLotAvailableByMap(RequestContext context, Set<Long> invTransactionIds) {
        return lotTransactionRepo.getPickByTransactionsRaw(context.getCompanyId(), invTransactionIds)
                .stream()
                .collect(Collectors.toMap(r -> (Long) r[0], r -> (Double) r[1]));
    }

    /*@Transactional
    public void calculateAdjustLot(RequestContext context, Long invHeaderId) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);

        if (Set.of(STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED,
                ApplicationConstants.STATUS_APPROVED).contains(invHeader.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }

        // Lay command tu transCode
        String command = ApplicationConstants.AdjustmentType.fromCode(invHeader.getTransCode())
                .map(type -> type == ApplicationConstants.AdjustmentType.ADJ_IN
                        ? ApplicationConstants.Command.INCREASE.name()
                        : ApplicationConstants.Command.DECREASE.name())
                .orElse(StringUtils.EMPTY);

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions =
                repo.getLotTransactionBy(context.getCompanyId(), invHeaderId);

        // Gom lai du lieu IDs
        Map<String, LotTransactionDTO> lotTransactionMap = new HashMap<>();
        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();

        lotTransactions.forEach(dto -> {
            String key = StringUtils.buildMultiKey(
                    dto.getLotId(), dto.getItemId(), dto.getSiteId(), dto.getWarehouseId()
            );
            lotTransactionMap.put(key, dto);

            Optional.ofNullable(dto.getLotId()).ifPresent(lotIds::add);
            Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(dto.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(dto.getWarehouseId()).ifPresent(warehouseIds::add);
        });

        // Lay danh sach LotMaster can dieu chinh
        List<LotMaster> lotMasters =
                lotService.findDataForAdjustLot(context, lotIds, itemIds, siteIds, warehouseIds);

        if (ObjectUtils.isEmpty(lotMasters)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data);
        }

        List<LotMaster> processLotMasters = new ArrayList<>();
        List<LotHistory> processLotHistories = new ArrayList<>();

        // Xu ly tung Lot
        lotMasters.forEach(entity -> {
            String key = StringUtils.buildMultiKey(
                    entity.getId(), entity.getItemId(), entity.getSiteId(), entity.getWarehouseId()
            );
            LotTransactionDTO lotTransactionDTO = lotTransactionMap.get(key);
            if (ObjectUtils.isEmpty(lotTransactionDTO)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data);
            }

            // Tao ra du lieu cu
            LotMaster oldEntity = buildOldLotMaster(entity);
            processLotMasters.add(oldEntity);

            // Dieu chinh So luong & Don gia
            double adjustQty = Optional.ofNullable(lotTransactionDTO.getQuantity()).orElse(0D);

            entity.setAvailable(entity.getQuantity() + adjustQty);
            entity.setTotalAmount(BigDecimal.valueOf(entity.getAvailable() * entity.getUnitCost()));
            processLotMasters.add(entity);

            // Tao ra du lieu lich su cu va moi
            LotHistory newHistory = buildLotHistory(entity, invHeader, command);
            LotHistory oldHistory = buildLotHistory(oldEntity, invHeader, command);
            processLotHistories.add(newHistory);
            processLotHistories.add(oldHistory);
        });

        // Tao ra 1 ket noi de chay cac Batch du lieu, khi co loi xay ra Rollback toan bo
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            connection.setAutoCommit(false);

            // Xu ly luu tru du lieu
            log.info("---> LotTransactionService.processSave() ---> LotMaster ---> uid: {}, size: {}", context.getRequester(), processLotMasters.size());
            lotMasterCustomRepo.processSaveAll(connection, context, processLotMasters);

            // Xu ly luu tru du lieu
            log.info("---> LotTransactionService.processSave() ---> LotHistory ---> uid: {}, size: {}", context.getRequester(), processLotHistories.size());
            lotHistoryCustomRepo.processSaveAll(connection, context, processLotHistories);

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
    }*/

    /*private LotMaster buildOldLotMaster(LotMaster entity) {
        LotMaster oldLot = MapperUtils.copy(entity, new LotMaster());
        oldLot.setId(snowflakeId.nextId());
        oldLot.markNotNew();
        oldLot.setStatus(ApplicationConstants.STATE_INACTIVE);
        return oldLot;
    }*/

    /*private LotHistory buildLotHistory(LotMaster source, InvHeader invHeader, String command) {
        LotHistory history = MapperUtils.copy(source, new LotHistory());
        history.setId(snowflakeId.nextId());
        history.setLotMasterId(source.getId());
        history.setTransCode(invHeader.getTransCode());
        history.setTransDate(new Date());
        history.setParentId(source.getId());
        history.setParentType(LotMaster.class.getSimpleName());
        history.setTotalAmount(BigDecimal.valueOf(source.getQuantity() * source.getUnitCost()));
        history.markNotNew();
        history.setStatus(ApplicationConstants.STATE_ACTIVE);
        history.setAction(invHeader.getTransaction());
        history.setCommand(command);
        return history;
    }*/

}
