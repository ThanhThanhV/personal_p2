package com.xdp.inv.handler.sync_calculation;

import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.handler.ref_usage.RefUsageProcessor;
import com.xdp.inv.observer.event.WarehouseSummaryEvent;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.CodeGeneratorService;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseHistoryDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_so.sdk.api.SharedRefUsageSoAPI;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.datasource.DataSourceUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

// isSync = true, la luong day tu cac he thong khac ve tu dong tao cac du lieu tinh toan luon
// isSync = false, la cac giao dich nhap tay tren he thong, nhung chua phe duyet, phe duyet thi se lay du lieu de tinh toan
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
    protected ItemSiteCustomRepo itemSiteCustomRepo;

    @Autowired
    protected ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo;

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
    protected ItemSiteService itemSiteService;

    @Autowired
    protected ItemWarehouseService itemWarehouseService;

    @Autowired
    protected ItemExchangeService itemExchangeService;

    @Autowired
    protected SupportService supportService;

    @Autowired
    protected SharedRefUsagePoAPI sharedRefUsagePoAPI;

    @Autowired
    protected SharedRefUsageSoAPI sharedRefUsageSoAPI;

    @Autowired
    protected TenantManager tenantManager;

    @Autowired
    protected ApplicationEventPublisher eventPublisher;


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

    protected <T, R> void processRefUsage(
            RequestContext context,
            InvHeaderDTO headerDTO,
            List<T> DTOs,
            ApplicationConstants.Application application,
            Predicate<T> filter,
            Function<T, R> mapper,
            RefUsageProcessor<R> processor,
            boolean isReturn
    ) {
        if (!Objects.equals(headerDTO.getApplication(), application.getValue())) {
            log.debug("---> Skip processRefUsage, application={}", headerDTO.getApplication());
            return;
        }

        List<R> refUsages = DTOs.stream()
                .filter(filter)
                .map(mapper)
                .toList();

        if (ObjectUtils.isEmpty(refUsages)) {
            log.debug("Not found refUsages");
            return;
        }

        if (isReturn) {
            processor.cancel(context, refUsages);
        } else {
            processor.save(context, refUsages);
        }
    }

    protected boolean validRefUsage(InvTransactionDTO dto) {
        return ObjectUtils.isNotEmpty(dto.getRefHeaderCode())
                && ObjectUtils.isNotEmpty(dto.getRefId())
                && ObjectUtils.isNotEmpty(dto.getItemId())
                && ObjectUtils.isNotEmpty(dto.getQuantity());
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

            // Luu Hang hoa theo Nha may
            itemSiteCustomRepo.processSaveAll(connection, context, rs.getItemSites());

            // Luu lich su Hang hoa theo Nha may
            itemSiteHistoryCustomRepo.processSaveAll(connection, context, rs.getItemSiteHistories());

            // Luu lich su Ton kho
            itemWarehouseHistoryCustomRepo.processSaveAll(connection, context, rs.getItemWarehouseHistories());

            // Luu Lo
            lotMasterCustomRepo.processSaveAll(connection, context, rs.getLots());

            // Luu lich su Lo
            lotHistoryCustomRepo.processSaveAll(connection, context, rs.getLotHistories());

            // Luu tuy chinh (Neu can)
            saveBatchOptionAll(connection, context, invHeaderDTO, rs, isSync);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", AbstractCalculationHandler.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        // Tong hop du lieu Item Warehouse
        summaryItemWarehouse(context, rs.getItemWarehouseHistories());
    }

    protected abstract void saveBatchOptionAll(
            Connection connection,
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            CalculationResult rs,
            boolean isSync
    );

    protected void summaryItemWarehouse(
            RequestContext context,
            List<ItemWarehouseHistoryDTO> historyDTOs
    ) {
        if (ObjectUtils.isEmpty(historyDTOs)) {
            return;
        }

        // Danh sach IDs
        List<Long> ids = historyDTOs.stream()
                .map(ItemWarehouseHistoryDTO::getId)
                .toList();

        log.info("""
                        ---> AbstractCalculationHandler.summaryItemWarehouse
                             IDs: {}
                        """,
                ids.stream()
                        .map(String::valueOf)
                        .collect(Collectors.joining(", "))
        );

        // Push Event
        WarehouseSummaryEvent warehouseSummaryEvent = new WarehouseSummaryEvent(this, context.getCompanyId(), ids);
        eventPublisher.publishEvent(warehouseSummaryEvent);
    }

}
