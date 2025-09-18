package com.xdp.inv.strategy.gr;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.model.ItemWareHouse;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseCustomRepo;
import com.xdp.inv.strategy.*;
import com.xdp.inv.strategy.gi.GoodsIssuesCalculationStrategy;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.exceptions.BusinessException;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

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

    public GoodsReceiveCalculationStrategy(DataSource dataSource,
                                           InvTransactionRepo invTransactionRepo,
                                           ItemWarehouseRepo itemWarehouseRepo,
                                           ItemSiteRepo itemSiteRepo,
                                           ItemWarehouseCustomRepo itemWarehouseCustomRepo,
                                           ItemSiteCustomRepo itemSiteCustomRepo) {
        super(dataSource, invTransactionRepo, itemWarehouseRepo, itemSiteRepo, itemWarehouseCustomRepo, itemSiteCustomRepo);
    }

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GR.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, InvHeaderRecord request, boolean isThrow) {
        return calculateCommon(
                context,
                request,
                isThrow,
                InvHeaderBusiness::buildOrUpdateItemWarehouse, // Strategy cho GR
                ApplicationConstants.TransactionType.GR.name(),
                GoodsReceiveCalculationStrategy.class.getSimpleName()
        );
    }

}
