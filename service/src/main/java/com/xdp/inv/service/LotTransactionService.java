package com.xdp.inv.service;

import com.xdp.inv.model.*;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.LotTransactionRequest;
import com.xdp.inv.dto.request.LotTransactionTransferRequest;
import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.inv.strategy.CalculationStrategyFactory;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotTransactionService {

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    final DataSource dataSource;

    final LotTransactionRepo lotTransactionRepo;
    final LotTransactionCustomRepo customRepo;

    final InvHeaderService invHeaderService;
    final InvAuditService invAuditService;
    final ItemService itemService;
    final LotService lotService;
    final SiteService siteService;
    final WarehouseService warehouseService;
    final CalculationStrategyFactory strategyFactory;

    @Autowired
    public LotTransactionService(DataSource dataSource,
                                 LotTransactionRepo lotTransactionRepo,
                                 LotTransactionCustomRepo customRepo,
                                 InvHeaderService invHeaderService,
                                 InvAuditService invAuditService,
                                 ItemService itemService,
                                 LotService lotService,
                                 SiteService siteService,
                                 WarehouseService warehouseService,
                                 CalculationStrategyFactory strategyFactory) {
        this.dataSource = dataSource;
        this.lotTransactionRepo = lotTransactionRepo;
        this.customRepo = customRepo;
        this.invHeaderService = invHeaderService;
        this.invAuditService = invAuditService;
        this.itemService = itemService;
        this.lotService = lotService;
        this.siteService = siteService;
        this.warehouseService = warehouseService;
        this.strategyFactory = strategyFactory;
    }

    @Transactional
    public Map<String, Object> testCalculate(RequestContext context, Long invHeaderId) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        return strategyFactory.calculate(context, invHeader.getTransaction(), invHeader.getStatus(), invHeader, true);
    }

    public Page<LotTransactionDTO> search(RequestContext context, LotTransactionSearch search, Pageable pageable) {
        return customRepo.search(context, search, pageable);
    }

    @Transactional
    public List<LotTransactionDTO> processSaveByAdjust(RequestContext context, Long invHeaderId, List<LotTransactionDTO> DTOs) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        return processSaveByAdjust(context, invHeader, DTOs);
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
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }

        // Thong tin kiem ke
        InvAudit invAudit = invAuditService.findByIdEntity(context, Long.parseLong(invHeader.getRefCode()));

        Set<Long> itemIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        DTOs.forEach(dto -> {
            if (Objects.equals(ApplicationConstants.LotAction.ADJ.name(), invHeader.getTransaction())) {
                BigDecimal diffQty = Optional.ofNullable(dto.getDifferentQuantity()).orElse(BigDecimal.ZERO);

                ApplicationConstants.AdjustmentType.fromCode(invHeader.getTransCode()).ifPresent(type -> {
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
                throw new BusinessException(ApplicationConstants.ValidationCode.exists_data);
            }

            dto.setInvHeaderId(invHeader.getId());
            dto.setTransCode(invHeader.getTransCode());
            dto.setSiteId(invAudit.getSiteId());
            dto.setWarehouseId(invAudit.getWarehouseId());
            dto.setQuantity(dto.getDifferentQuantity().doubleValue());

            ValidateUtils.checkExists(itemByMap, dto.getItemId(), ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            ValidateUtils.checkExists(lotByMap, dto.getLotId(), ApplicationConstants.ValidationCode.lot_not_found);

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
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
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
            throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }

        List<LotTransactionDTO> sourceDTOs = transferRequest.getLotTransactionDTOs();
        List<LotTransactionDTO> targetDTOs = new ArrayList<>();

        Long siteId = transferRequest.getSiteId();
        Long warehouseId = transferRequest.getWarehouseId();
        Long toWarehouseId = transferRequest.getToWarehouseId();

        if (ObjectUtils.isEmpty(sourceDTOs)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        siteService.findById(context, siteId);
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
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        } else if (lotByMap.size() != lotIds.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_not_found);
        }

        sourceDTOs.forEach(sourceDTO -> {
            String transferCode = String.format("TRANSFER_%s", snowflakeId.nextId());

            sourceDTO.setNew(true);
            String key = StringUtils.buildMultiKey(
                    sourceDTO.getSiteId(), sourceDTO.getWarehouseId(),
                    sourceDTO.getLotId(), sourceDTO.getItemId()
            );
            if (existKey.contains(key)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.exists_data);
            }

            ValidateUtils.checkExists(itemByMap, sourceDTO.getItemId(), ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            ValidateUtils.checkExists(lotByMap, sourceDTO.getLotId(), ApplicationConstants.ValidationCode.lot_not_found);

            sourceDTO.setRefCode(transferCode);
            sourceDTO.setRefType(ApplicationConstants.TransferType.SOURCE.getValue());
            sourceDTO.setInvHeaderId(invHeader.getId());
            sourceDTO.setTransCode(invHeader.getTransCode());
            sourceDTO.setSiteId(siteId);
            sourceDTO.setWarehouseId(warehouseId);
            sourceDTO.setAction("INV-TRN");

            // Lay lai thong tin Unit
            LotMaster lotMaster = lotByMap.getOrDefault(sourceDTO.getLotId(), new LotMaster());
            sourceDTO.setUnit(Optional.ofNullable(sourceDTO.getUnit()).orElse(lotMaster.getUnit()));
            sourceDTO.setUnitCost(Optional.ofNullable(sourceDTO.getUnitCost()).orElse(lotMaster.getUnitCost()));

            LotTransactionDTO targetDTO = MapperUtils.copy(sourceDTO, new LotTransactionDTO());
            targetDTO.setRefType(ApplicationConstants.TransferType.TARGET.getValue());
            targetDTO.setWarehouseId(toWarehouseId);
            targetDTOs.add(targetDTO);
        });

        List<LotTransactionDTO> DTOs = new ArrayList<>(sourceDTOs);
        DTOs.addAll(targetDTOs);

        // Tao ra 1 ket noi de chay cac Batch du lieu, khi co loi xay ra Rollback toan bo
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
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
    public void deleteBy(RequestContext context, LotTransactionRequest request) {
        InvHeader invHeader = invHeaderService.findById(context, request.getInvHeaderId());

        String refType = ("INV".equals(invHeader.getTransaction()) && "INV-TRN".equals(invHeader.getTransCode()))
                ? ApplicationConstants.LotAction.TRANSFER.name()
                : ApplicationConstants.Symbol.HASHTAG.getValue();

        // Chi cho phep thao tac voi kiem ke Tao moi
        if (!Objects.equals(ApplicationConstants.STATUS_NEW, invHeader.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }

        List<LotTransactionDTO> existDTOs = customRepo.getListBy(context, invHeader.getId(), refType, request.getIds());

        if (ObjectUtils.isEmpty(existDTOs)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found_data_delete);
        }

        Set<Long> deleteIds = existDTOs.stream()
                .flatMap(dto -> {
                    Stream<Long> transferId = Optional.ofNullable(dto.getLotTransactionTransferDTO())
                            .map(LotTransactionTransferDTO::getId).stream();
                    return Stream.concat(Stream.of(dto.getId()), transferId);
                })
                .collect(Collectors.toSet());

        customRepo.deleteByIds(context, deleteIds);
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
