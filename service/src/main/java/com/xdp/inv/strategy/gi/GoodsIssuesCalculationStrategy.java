 package com.xdp.inv.strategy.gi;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemWareHouse;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.custom.ItemWarehouseCustomRepo;
import com.xdp.inv.strategy.CalculationStrategy;
import com.xdp.inv.strategy.InvHeaderRequest;
import com.xdp.inv.strategy.InvHeaderValidator;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

/**
 * GI - Goods Issues: Xuat hang
 * Khi phe duyet ---> Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 */
@Component
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GoodsIssuesCalculationStrategy implements CalculationStrategy<InvHeaderRequest> {

    final DataSource dataSource;

    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemWarehouseCustomRepo itemWarehouseCustomRepo;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, InvHeaderRequest request, boolean isThrow) {
        InvHeader invHeader = request.invHeader();
        List<LotMaster> lotMasters = request.lotMasters();

        Map<String, Object> result = InvHeaderValidator.validate(invHeader, lotMasters, ApplicationConstants.TransactionType.GI.name(), isThrow);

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

        // Lay danh sach ItemWarehouse
        Map<String, ItemWareHouse> itemWareHouseByMap = itemWarehouseRepo
                .getItemWareHouseBy(context.getCompanyId(), siteIds, warehouseIds, itemIds, units)
                .stream()
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));

        List<ItemWareHouse> processItemWareHouses = new ArrayList<>();

        lotMasters.forEach(item -> {
            String key = StringUtils.buildMultiKey(
                    item.getUnit(), item.getItemId(), item.getSiteId(), item.getWarehouseId()
            );
            ItemWareHouse itemWareHouse = itemWareHouseByMap.get(key);

            if (ObjectUtils.isEmpty(itemWareHouse)) {
                itemWareHouse = MapperUtils.copy(item, new ItemWareHouse());
                itemWareHouse.setId(null);
                itemWareHouse.setVersion(0L);
                itemWareHouse.setStatus(ApplicationConstants.STATE_ACTIVE);
            } else {
                itemWareHouse.setAvailable(itemWareHouse.getAvailable() + item.getAvailable());
            }
            processItemWareHouses.add(itemWareHouse);
        });

        boolean isError = result.get("status").equals("error");
        if (isError) {
            return result;
        }

        // Batch save
        try (Connection connection = DataSourceUtils.getConnection(dataSource)) {
            connection.setAutoCommit(false);

            CommonUtils.saveBatch(ItemWareHouse.class.getSimpleName(), processItemWareHouses.size(), c -> itemWarehouseCustomRepo.processSaveAll(c, context, processItemWareHouses), connection, context);

            connection.commit();
        } catch (Exception e) {
            log.error("---> GoodsIssuesCalculationStrategy.calculate() ---> Catch: {}", e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        }

        return result;
    }

}
