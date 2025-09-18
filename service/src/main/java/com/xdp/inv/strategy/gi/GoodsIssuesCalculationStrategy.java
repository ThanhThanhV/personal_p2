package com.xdp.inv.strategy.gi;

import com.xdp.inv.dto.ItemSiteDTO;
import com.xdp.inv.dto.ItemWarehouseDTO;
import com.xdp.inv.dto.LotTransactionDTO;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseCustomRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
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
 * GI - Goods Issues: Xuat hang
 * Khi phe duyet ---> Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GoodsIssuesCalculationStrategy
        extends AbstractCalculationStrategy
        implements CalculationStrategy<InvHeaderRecord> {

    protected GoodsIssuesCalculationStrategy(
            DataSource dataSource,
            InvTransactionRepo invTransactionRepo,
            ItemWarehouseRepo itemWarehouseRepo,
            ItemSiteRepo itemSiteRepo,
            ItemWarehouseCustomRepo itemWarehouseCustomRepo,
            ItemSiteCustomRepo itemSiteCustomRepo,
            LotTransactionRepo lotTransactionRepo,
            LotTransactionCustomRepo lotTransactionCustomRepo
    ) {
        super(
                dataSource,
                invTransactionRepo,
                itemWarehouseRepo,
                itemSiteRepo,
                itemWarehouseCustomRepo,
                itemSiteCustomRepo,
                lotTransactionRepo,
                lotTransactionCustomRepo
        );
    }

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    @Override
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderRecord request, boolean isThrow) {
        InvHeader invHeader = request.invHeader();
        List<LotMaster> lotMasters = request.lotMasters();

        Map<String, Object> result = InvHeaderValidator.validate(
                invHeader, lotMasters, prevStatus, getType(), isThrow
        );

        List<ItemWarehouseDTO> processItemWareHouses = new ArrayList<>();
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
        Map<String, List<ItemTransactionResponse>> itemTransactionResponseGroupByMap = new HashMap<>();
        // Map<String, ItemTransactionResponse> lastTransactionResponseByMap = new HashMap<>();

        for (ItemTransactionResponse item : invTransactionRepo.getByHeader(context.getCompanyId(), invHeader.getId())) {
            String key = StringUtils.buildMultiKey(item.getUnit(), item.getItemId(), item.getFromSite());

            // Gom group theo key
            itemTransactionResponseGroupByMap
                    .computeIfAbsent(key, k -> new ArrayList<>())
                    .add(item);

            // Cap nhap transaction cuoi cung theo ngay
            // lastTransactionResponseByMap.merge(key, item, (oldVal, newVal) -> newVal.getCreateDate().after(oldVal.getCreateDate()) ? newVal : oldVal);
        }

        // Lay danh sach va Map LotTransaction
        Map<String, LotTransactionDTO> lotTransactionDTOByMap = getLotTransactionByMap(context, invHeader.getId());

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds, units);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = getItemSiteDTOByMap(context, siteIds, itemIds, units);

        // Xu ly du lieu Tu LotMaster
        lotMasters.forEach(lotMaster -> {
            String key = StringUtils.buildMultiKey(lotMaster.getUnit(), lotMaster.getItemId(), lotMaster.getSiteId(), lotMaster.getWarehouseId());
            ItemWarehouseDTO itemWarehouseDTO = InvHeaderBusiness.buildOrUpdateItemWarehouseDiff(key, itemWareHouseDTOByMap, lotMaster);
            processItemWareHouses.add(itemWarehouseDTO);

            String itemSiteKey = StringUtils.buildMultiKey(lotMaster.getUnit(), lotMaster.getItemId(), lotMaster.getSiteId());
            double newAvailable = Optional.ofNullable(itemWarehouseDTO.getAvailable()).orElse(0D);
            totalAvailableByMap.merge(itemSiteKey, newAvailable, Double::sum);
        });

        // Xu ly ItemTransaction de tinh gia trung binh
        List<ItemSiteDTO> processItemSites = itemTransactionResponseGroupByMap
                .entrySet()
                .stream()
                .map(entry -> InvHeaderBusiness.buildOrUpdateItemSiteV2(
                        context,
                        entry.getKey(),
                        itemSiteDTOByMap,
                        totalAvailableByMap,
                        lotTransactionDTOByMap,
                        entry.getValue()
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
            CommonUtils.saveBatch(ItemSiteDTO.class.getSimpleName(), processItemSites.size(), c -> itemSiteCustomRepo.processSaveAll(c, context, processItemSites), connection, context);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", GoodsIssuesCalculationStrategy.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        return result;
    }

}
