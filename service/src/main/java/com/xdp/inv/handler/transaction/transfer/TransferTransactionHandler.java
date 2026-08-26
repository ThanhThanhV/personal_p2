package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BaseTransactionHandler;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Entry point lưu chi tiết điều chuyển V1 bằng payload LotTransaction.
 *
 * @deprecated Dùng {@code TransferV2TransactionHandler} với type {@code TRANSFER}.
 */
@Deprecated(since = "Transfer V2", forRemoval = true)
@Component
@Slf4j
public class TransferTransactionHandler extends BaseTransactionHandler<LotTransactionDTO> {

    private final TransferTransactionBusiness business;
    private final RedisLockService redisLockService;

    @PersistenceContext
    private EntityManager entityManager;

    public TransferTransactionHandler(
            TransferTransactionBusiness business,
            RedisLockService redisLockService
    ) {
        this.business = business;
        this.redisLockService = redisLockService;
    }

    @Override
    public List<String> getTypes() {
        return List.of("TRN-*", "TRN");
    }

    @Override
    protected BusinessHandler<LotTransactionDTO> getBusinessHandler() {
        return business;
    }

    /**
     * Dùng chung khóa header với start/finish để không thể vừa sửa cặp điều chuyển
     * vừa gửi duyệt. Phần lưu chi tiết vẫn chạy batch trong một transaction.
     */
    @Override
    @Transactional
    public Map<Long, List<InfoMessageDTO>> processSave(
            RequestContext context,
            InvHeader header,
            TransactionRequest<LotTransactionDTO> request
    ) {
        String documentLock = RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(),
                header.getId()
        );

        return redisLockService.executeMultiLock(
                List.of(documentLock),
                () -> super.processSave(context, header, request),
                2,
                100
        );
    }

    @Override
    protected RefTransactionResponse loadReferences(
            RequestContext context, InvHeader header,
            IdCollector collector, Set<Long> deleteIds
    ) {
        RefTransactionResponse response = new RefTransactionResponse();
        Set<Long> ids = new HashSet<>(collector.getRecordIds());
        if (ObjectUtils.isNotEmpty(deleteIds)) ids.addAll(deleteIds);
        if (ObjectUtils.isNotEmpty(ids)) {
            lotTransactionRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), ids)
                    .forEach(entity -> response.getLotTransactionDTOMap().put(
                            entity.getId(), MapperUtils.copy(entity, new LotTransactionDTO())));
        }
        response.setCompany(configService.isCompany(context));
        return response;
    }

    @Override
    protected void enrichReferences(
            RequestContext context, boolean showError, InvHeader header,
            IdCollector collector, RefTransactionResponse response,
            List<LotTransactionDTO> records,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        Set<String> itemCodes = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> targetTransactionIds = new HashSet<>();

        records.forEach(row -> {
            collect(row, itemCodes, itemIds, lotCodes, lotIds, locationCodes, locationIds,
                    warehouseCodes, warehouseIds, siteCodes, siteIds);
            LotTransactionTransferDTO target = row.getLotTransactionTransferDTO();
            if (target != null) {
                add(target.getItemCode(), itemCodes);
                add(target.getItemId(), itemIds);
                add(target.getLocationCode(), locationCodes);
                add(target.getLocationId(), locationIds);
                add(target.getLocationCode(), warehouseCodes);
                add(target.getWarehouseCode(), warehouseCodes);
                add(target.getWarehouseId(), warehouseIds);
                add(target.getSiteCode(), siteCodes);
                add(target.getSiteId(), siteIds);
                add(target.getId(), targetTransactionIds);
            }
        });
        if (ObjectUtils.isNotEmpty(targetTransactionIds)) {
            lotTransactionRepo.findAllByCompanyIdAndIdIn(
                            context.getCompanyId(), targetTransactionIds)
                    .forEach(entity -> response.getLotTransactionDTOMap().put(
                            entity.getId(), MapperUtils.copy(entity, new LotTransactionDTO())));
        }

        Map<String, ItemDTO> items = new HashMap<>(itemClient.getMapByCodes(context, itemCodes));
        itemClient.getMapByIds(context, itemIds).values()
                .forEach(item -> items.putIfAbsent(item.getCode(), item));
        response.setItemDTOMap(items);

        Map<String, LotMasterDTO> lots = lotMasterRepo
                .findByCompanyIdAndCodeIn(context.getCompanyId(), lotCodes)
                .map(entity -> MapperUtils.copy(entity, new LotMasterDTO()))
                .collect(Collectors.toMap(LotMasterDTO::getCode, Function.identity(), (a, b) -> a));
        lotMasterRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds).stream()
                .map(entity -> MapperUtils.copy(entity, new LotMasterDTO()))
                .forEach(lot -> lots.putIfAbsent(lot.getCode(), lot));
        lots.values().forEach(lot -> {
            add(lot.getLocationCode(), locationCodes);
            add(lot.getLocationId(), locationIds);
            add(lot.getWarehouseCode(), warehouseCodes);
            add(lot.getSiteCode(), siteCodes);
        });
        response.setLotMasterDTOMap(lots);
        response.setLotMasterDTOs(new ArrayList<>(lots.values()));

        Map<String, WarehouseLocationDTO> locations =
                new HashMap<>(warehouseLocationService.getByCodes(context, locationCodes));
        warehouseLocationService.getMapByIds(context, locationIds).values()
                .forEach(location -> locations.putIfAbsent(location.getCode(), location));
        locations.values().forEach(location -> {
            add(location.getWarehouseCode(), warehouseCodes);
            add(location.getWarehouseId(), warehouseIds);
            add(location.getSiteCode(), siteCodes);
            add(location.getSiteId(), siteIds);
        });
        response.setWarehouseLocationDTOMap(locations);

        Map<String, WarehouseDTO> warehouses =
                new HashMap<>(warehouseService.getMapByCodes(context, warehouseCodes));
        warehouseService.getMapByIds(context, warehouseIds).values()
                .forEach(warehouse -> warehouses.putIfAbsent(warehouse.getCode(), warehouse));
        warehouses.values().forEach(warehouse -> {
            add(warehouse.getSiteCode(), siteCodes);
            add(warehouse.getSiteId(), siteIds);
        });
        response.setWarehouseDTOMap(warehouses);

        Map<String, SiteDTO> sites = new HashMap<>(siteClient.getMapByCodes(context, siteCodes));
        siteClient.getMapByIds(context, siteIds).values()
                .forEach(site -> sites.putIfAbsent(site.getCode(), site));
        response.setSiteDTOMap(sites);
    }

    @Override
    protected void persistAll(
            RequestContext context, InvHeader header,
            RefTransactionResponse response, Set<Long> deleteIds
    ) {
        List<LotTransactionDTO> transactions = new ArrayList<>(
                response.getLotTransactionDTOMap().values()
        );
        if (ObjectUtils.isNotEmpty(transactions)) {
            ApplicationConstants.ValidationCode pairValidation =
                    TransferPairValidator.validateDTOs(transactions);
            if (pairValidation != null) {
                throw new BusinessException(pairValidation);
            }
        }

        Set<String> refCodes = Collections.emptySet();
        if (ObjectUtils.isNotEmpty(deleteIds) && !deleteIds.contains(-1L)) {
            refCodes = lotTransactionRepo
                    .findAllByCompanyIdAndIdIn(context.getCompanyId(), deleteIds).stream()
                    .map(LotTransaction::getRefCode).filter(ObjectUtils::isNotEmpty)
                    .collect(Collectors.toSet());
        }

        DataSource dataSource = null;
        Connection connection = null;
        boolean localTransaction = false;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            localTransaction = !DataSourceUtils.isConnectionTransactional(connection, dataSource);

            if (localTransaction) {
                connection.setAutoCommit(false);
            }

            if (ObjectUtils.isNotEmpty(refCodes)) {
                lotTransactionCustomRepo.deleteByRefCodes(connection, context, refCodes);
            }

            lotTransactionCustomRepo.processSaveAll(connection, context, transactions);

            entityManager.clear();

            if (ObjectUtils.isNotEmpty(response.getInvAccountingDTOs())) {
                invAccountingCustomRepo.processSaveAll(connection, context, response.getInvAccountingDTOs());
            }

            invHeaderCustomRepo.updateAmount(connection, context, header);

            if (localTransaction) {
                connection.commit();
            }
        } catch (Exception exception) {
            if (localTransaction && connection != null) {
                try {
                    connection.rollback();
                } catch (Exception rollbackException) {
                    log.error(
                            "Khong the rollback batch luu giao dich TRN: {}",
                            rollbackException.getMessage(),
                            rollbackException
                    );
                }
            }

            throw new BusinessException("1997", exception.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void collect(
            LotTransactionDTO row, Set<String> itemCodes, Set<Long> itemIds,
            Set<String> lotCodes, Set<Long> lotIds, Set<String> locationCodes,
            Set<Long> locationIds, Set<String> warehouseCodes, Set<Long> warehouseIds,
            Set<String> siteCodes, Set<Long> siteIds
    ) {
        add(row.getItemCode(), itemCodes);
        add(row.getItemId(), itemIds);
        add(row.getLotCode(), lotCodes);
        add(row.getLotId(), lotIds);
        add(row.getLocationCode(), locationCodes);
        add(row.getLocationId(), locationIds);
        add(row.getLocationCode(), warehouseCodes);
        add(row.getWarehouseCode(), warehouseCodes);
        add(row.getWarehouseId(), warehouseIds);
        add(row.getSiteCode(), siteCodes);
        add(row.getSiteId(), siteIds);
    }

    private static <T> void add(T value, Set<T> set) {
        com.xdp.inv.utils.MapUtils.add(value, set);
    }
}
