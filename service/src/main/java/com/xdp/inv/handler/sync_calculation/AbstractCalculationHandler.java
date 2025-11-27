package com.xdp.inv.handler.sync_calculation;

import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.CodeGeneratorService;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.CommonUtils;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.*;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class AbstractCalculationHandler {

    final SnowflakeId snowflakeId = SnowflakeId.getInstance();

    Set<Integer> checkApprovedStatuses = Set.of(
            ApplicationConstants.STATUS_REJECTED,
            ApplicationConstants.STATUS_CANCELLED,
            ApplicationConstants.STATUS_APPROVED
    );

    Set<Integer> checkCancelStatuses = Set.of(
            ApplicationConstants.STATUS_NEW,
            ApplicationConstants.STATUS_PENDING
    );

    @Autowired
    protected ScmProperties scmProperties;

    @Autowired
    protected InvHeaderCustomRepo invHeaderCustomRepo;

    @Autowired
    protected InvTransactionRepo invTransactionRepo;

    @Autowired
    protected ItemClient itemClient;

    @Autowired
    protected ItemSiteRepo itemSiteRepo;

    @Autowired
    protected ItemSiteCustomRepo itemSiteCustomRepo;

    @Autowired
    protected ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo;

    @Autowired
    protected ItemWarehouseRepo itemWarehouseRepo;

    @Autowired
    protected ItemWarehouseCustomRepo itemWarehouseCustomRepo;

    @Autowired
    protected ItemWarehouseHistoryCustomRepo itemWarehouseHistoryCustomRepo;

    @Autowired
    protected LotTransactionRepo lotTransactionRepo;

    @Autowired
    protected LotTransactionCustomRepo lotTransactionCustomRepo;

    @Autowired
    protected InvTransactionCustomRepo invTransactionCustomRepo;

    @Autowired
    protected InvAccountingCustomRepo invAccountingCustomRepo;

    @Autowired
    protected LotMasterRepo lotMasterRepo;

    @Autowired
    protected LotMasterCustomRepo lotMasterCustomRepo;

    @Autowired
    protected LotHistoryCustomRepo lotHistoryCustomRepo;

    @Autowired
    protected CodeGeneratorService codeGeneratorService;

    @Autowired
    protected ItemExchangeService itemExchangeService;

    @Autowired
    protected SupportService supportService;

    @Autowired
    protected TenantManager tenantManager;


    // ================== COMMON UTILS ==================

    protected String generateCode(RequestContext context, Map<String, Object> request) {
        try {
            return supportService.generateCode(
                    context,
                    ApplicationConstants.EntityType.lot,
                    request
            );
            // return codeGeneratorService.generateCode(context, "Lot", null, request);
        } catch (Exception e) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_generator_not_found);
        }
    }

    protected Map<String, LotTransactionDTO> getLotTransactionByMap(
            RequestContext context,
            Long invHeaderId
    ) {
        return lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), invHeaderId)
                .collect(Collectors.toMap(
                        lt -> StringUtils.buildMultiKey(lt.getUnit(), lt.getItemId(), lt.getSiteId()),
                        lt -> MapperUtils.copy(lt, new LotTransactionDTO()),
                        (oldVal, newVal) -> newVal.getCreateDate().after(oldVal.getCreateDate()) ? newVal : oldVal
                ));
    }

    public DataSource getDataSource(RequestContext context) {
        try {
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            return tenantManager.getCurrentDataSource();
        } catch (Exception e) {
            log.error("---> AbstractCalculationStrategy.getDataSource() ---> Error: {}", e.getMessage(), e);
        }
        return null;
    }

    protected List<LotMasterDTO> getLotMasterDTOs(
            RequestContext context,
            Set<Long> lotIds
    ) {
        return lotMasterRepo.getLotMasterDTOsBy(
                context.getCompanyId(), lotIds, ApplicationConstants.ENTITY_ACTIVE
        ).collect(Collectors.toList());
    }

    protected List<LotMasterDTO> getLotMasterDTOs(
            RequestContext context,
            Set<Long> lotIds,
            Set<Long> itemIds,
            Set<Long> siteIds,
            Set<Long> warehouseIds
    ) {
        return lotMasterRepo.getLotMasterDTOsBy(
                context.getCompanyId(), lotIds, itemIds,
                siteIds, warehouseIds, ApplicationConstants.ENTITY_ACTIVE
        ).collect(Collectors.toList());
    }

    protected Map<String, LotMasterDTO> getLotMasterDTOByMap(
            RequestContext context,
            Set<Long> lotIds,
            Set<Long> itemIds,
            Set<Long> siteIds,
            Set<Long> warehouseIds
    ) {
        return lotMasterRepo.getLotMasterDTOsBy(
                        context.getCompanyId(), lotIds, itemIds, siteIds, warehouseIds, ApplicationConstants.ENTITY_ACTIVE
                )
                .collect(Collectors.toMap(
                        lm -> StringUtils.buildMultiKey(lm.getId(), lm.getItemId(), lm.getSiteId(), lm.getWarehouseId()),
                        lm -> lm
                ));
    }

    protected Map<String, List<LotMasterDTO>> getLotMasterDTOGroupByMap(
            RequestContext context,
            Set<Long> lotIds,
            Set<Long> itemIds,
            Set<Long> siteIds,
            Set<Long> warehouseIds
    ) {
        return lotMasterRepo.getLotMasterDTOsBy(
                        context.getCompanyId(), lotIds, itemIds, siteIds, warehouseIds, ApplicationConstants.ENTITY_ACTIVE
                )
                .collect(Collectors.groupingBy(lm -> StringUtils.buildMultiKey(lm.getUnit(), lm.getItemId(), lm.getSiteId(), lm.getWarehouseId())));
    }

    protected Map<String, List<LotMasterDTO>> getLotMasterDTOGroupByMap(
            RequestContext context,
            Set<Long> lotIds
    ) {
        return lotMasterRepo.getLotMasterDTOsBy(
                        context.getCompanyId(), lotIds, ApplicationConstants.ENTITY_ACTIVE
                )
                .collect(Collectors.groupingBy(lm -> StringUtils.buildMultiKey(lm.getUnit(), lm.getItemId(), lm.getSiteId(), lm.getWarehouseId())));
    }

    protected Map<String, ItemWarehouseDTO> getItemWarehouseDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> itemIds
    ) {
        return itemWarehouseRepo
                .getItemWareHouseDTOsBy(context.getCompanyId(), siteIds, warehouseIds, itemIds)
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));
    }

    protected Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> itemIds
    ) {
        return itemSiteRepo
                .getItemSiteDTOsBy(context.getCompanyId(), siteIds, itemIds)
                .collect(Collectors.toMap(
                        is -> StringUtils.buildMultiKey(is.getUnit(), is.getItemId(), is.getSiteId()),
                        is -> is
                ));
    }

    protected Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<Long> itemIds
    ) {
        return itemSiteRepo
                .getItemSiteDTOsBy(context.getCompanyId(), Set.of(-1L), itemIds)
                .collect(Collectors.toMap(
                        is -> StringUtils.buildMultiKey(is.getUnit(), is.getItemId(), 0),
                        is -> is
                ));
    }

    protected Map<Long, ItemDTO> getItemDTOByMap(
            RequestContext context,
            Set<Long> itemIds
    ) {
        return itemClient.getMapByIds(context, itemIds);
    }

    protected void saveBatchAll(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            CalculationResult rs,
            boolean isSync
    ) {
        DataSource dataSource = null;
        Connection connection = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            CommonUtils.saveBatch("ItemWarehouse", rs.getItemWarehouses().size(),
                    c -> itemWarehouseCustomRepo.processSaveAll(c, context, rs.getItemWarehouses()),
                    connection, context
            );

            CommonUtils.saveBatch("ItemWarehouseHistory", rs.getItemWarehouseHistories().size(),
                    c -> itemWarehouseHistoryCustomRepo.processSaveAll(c, context, rs.getItemWarehouseHistories()),
                    connection, context
            );

            CommonUtils.saveBatch("ItemSite", rs.getItemSites().size(),
                    c -> itemSiteCustomRepo.processSaveAll(c, context, rs.getItemSites()),
                    connection, context
            );

            CommonUtils.saveBatch("ItemSiteHistory", rs.getItemSiteHistories().size(),
                    c -> itemSiteHistoryCustomRepo.processSaveAll(c, context, rs.getItemSiteHistories()),
                    connection, context
            );

            CommonUtils.saveBatch("LotMaster", rs.getLots().size(),
                    c -> lotMasterCustomRepo.processSaveAll(c, context, rs.getLots()),
                    connection, context
            );

            CommonUtils.saveBatch("LotHistory", rs.getLotHistories().size(),
                    c -> lotHistoryCustomRepo.processSaveAll(c, context, rs.getLotHistories()),
                    connection, context
            );

            saveBatchOptionAll(connection, context, invHeaderDTO, rs, isSync);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", AbstractCalculationHandler.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    protected void saveBatchOptionAll(
            Connection connection,
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            CalculationResult rs,
            boolean isSync
    ) {
        log.info("---> AbstractCalculationStrategy.saveBatchOptionAll() ---> Init...");
    }

}
