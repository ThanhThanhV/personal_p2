package com.xdp.inv.strategy.gr;

import com.xdp.inv.dto.*;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemWareHouse;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.strategy.AbstractCalculationStrategy;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.inv_header.InvHeaderBusiness;
import com.xdp.inv.strategy.inv_header.InvHeaderRecord;
import com.xdp.inv.strategy.inv_header.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.exceptions.BusinessException;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;

/**
 * GR - Goods Receive: Nhap hang
 * Khi phe duyet:
 * - Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 * - Tinh toan lai gia cua Item tren ItemSite theo pricing method (AVG, FIFO, LIFO , FEFO)
 * - Phan nay chi tinh AVG (Gia trung binh)
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GoodsReceiveCalculationStrategy
        extends AbstractCalculationStrategy
        implements CalculationStrategy<InvHeaderRecord> {

    protected GoodsReceiveCalculationStrategy(
            DataSource dataSource,
            InvTransactionRepo invTransactionRepo,
            ItemSiteRepo itemSiteRepo,
            ItemSiteCustomRepo itemSiteCustomRepo,
            ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo,
            ItemWarehouseRepo itemWarehouseRepo,
            ItemWarehouseCustomRepo itemWarehouseCustomRepo,
            ItemWarehouseHistoryCustomRepo itemWarehouseHistoryCustomRepo,
            LotTransactionRepo lotTransactionRepo,
            LotTransactionCustomRepo lotTransactionCustomRepo
    ) {
        super(
                dataSource,
                invTransactionRepo,
                itemSiteRepo,
                itemSiteCustomRepo,
                itemSiteHistoryCustomRepo,
                itemWarehouseRepo,
                itemWarehouseCustomRepo,
                itemWarehouseHistoryCustomRepo,
                lotTransactionRepo,
                lotTransactionCustomRepo
        );
    }

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GR.name();
    }

    @Override
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderRecord request, boolean isThrow) {
        InvHeader invHeader = request.invHeader();
        List<LotMaster> lotMasters = request.lotMasters();

        Map<String, Object> result = InvHeaderValidator.validate(
                invHeader, lotMasters, prevStatus, getType(), isThrow
        );

        List<ItemWarehouseDTO> processItemWareHouses = new ArrayList<>();
        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<String> units = new HashSet<>();

        lotMasters.forEach(item -> {
            Optional.ofNullable(item.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(item.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(item.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(item.getUnit()).ifPresent(units::add);
        });

        // Lay danh sach va Map Item tu InvTransaction
        Map<String, List<InvTransactionDTO>> invTransactionDTOGroupByMap = new HashMap<>();
        Map<String, InvTransactionDTO> lastInvTransactionDTOByMap = new HashMap<>();

        for (InvTransactionDTO tranDTO : invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), invHeader.getId(), warehouseIds, siteIds, itemIds)) {
            String key = StringUtils.buildMultiKey(tranDTO.getUnit(), tranDTO.getItemId(), tranDTO.getFromSite());

            // Gom group theo key
            invTransactionDTOGroupByMap
                    .computeIfAbsent(key, k -> new ArrayList<>())
                    .add(tranDTO);

            // Cap nhap transaction cuoi cung theo ngay
            lastInvTransactionDTOByMap.merge(key, tranDTO, (oldVal, newVal) -> newVal.getCreateDate().after(oldVal.getCreateDate()) ? newVal : oldVal);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds, units);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteByDTOMap = getItemSiteDTOByMap(context, siteIds, itemIds, units);

        // Xu ly du lieu Tu LotMaster
        lotMasters.forEach(lotMaster -> {
            String key = StringUtils.buildMultiKey(lotMaster.getUnit(), lotMaster.getItemId(), lotMaster.getSiteId(), lotMaster.getWarehouseId());
            ItemWarehouseDTO itemWarehouseDTO = InvHeaderBusiness.buildOrUpdateItemWarehouse(key, lotMaster, itemWareHouseDTOByMap, processItemWarehouseHistories);
            processItemWareHouses.add(itemWarehouseDTO);

            String itemSiteKey = StringUtils.buildMultiKey(lotMaster.getUnit(), lotMaster.getItemId(), lotMaster.getSiteId());
            double newAvailable = Optional.ofNullable(itemWarehouseDTO.getAvailable()).orElse(0D);
            totalAvailableByMap.merge(itemSiteKey, newAvailable, Double::sum);
        });

        // Xu ly ItemTransaction de tinh gia trung binh
        List<ItemSiteDTO> processItemSites = invTransactionDTOGroupByMap
                .entrySet()
                .stream()
                .map(entry -> InvHeaderBusiness.buildOrUpdateItemSite(
                        context,
                        entry.getKey(),
                        itemSiteByDTOMap,
                        totalAvailableByMap,
                        lastInvTransactionDTOByMap,
                        entry.getValue(),
                        processItemSiteHistories
                ))
                .toList();

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            connection.setAutoCommit(false);

            CommonUtils.saveBatch(ItemWarehouseDTO.class.getSimpleName(), processItemWareHouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWareHouses), connection, context);
            CommonUtils.saveBatch(ItemWarehouseHistoryDTO.class.getSimpleName(), processItemWarehouseHistories.size(), c -> itemWarehouseHistoryCustomRepo.processSaveAll(c, context, processItemWarehouseHistories), connection, context);
            CommonUtils.saveBatch(ItemSiteDTO.class.getSimpleName(), processItemSites.size(), c -> itemSiteCustomRepo.processSaveAll(c, context, processItemSites), connection, context);
            CommonUtils.saveBatch(ItemSiteHistoryDTO.class.getSimpleName(), processItemSiteHistories.size(), c -> itemSiteHistoryCustomRepo.processSaveAll(c, context, processItemSiteHistories), connection, context);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", GoodsReceiveCalculationStrategy.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return result;
    }

}
