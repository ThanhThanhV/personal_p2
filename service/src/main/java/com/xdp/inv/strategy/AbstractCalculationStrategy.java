package com.xdp.inv.strategy;

import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.CodeGeneratorService;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class AbstractCalculationStrategy {

    Set<Integer> checkApprovedStatuses = Set.of(
            ApplicationConstants.STATUS_REJECTED,
            ApplicationConstants.STATUS_CANCELLED,
            ApplicationConstants.STATUS_APPROVED
    );

    Set<Integer> checkCancelStatuses = Set.of(
            ApplicationConstants.STATUS_NEW,
            ApplicationConstants.STATUS_PENDING
    );

    final DataSource dataSource;

    @Autowired
    ScmProperties scmProperties;

    @Autowired
    InvHeaderCustomRepo invHeaderCustomRepo;

    @Autowired
    InvTransactionRepo invTransactionRepo;

    @Autowired
    ItemRepo itemRepo;

    @Autowired
    ItemSiteRepo itemSiteRepo;

    @Autowired
    ItemSiteCustomRepo itemSiteCustomRepo;

    @Autowired
    ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo;

    @Autowired
    ItemWarehouseRepo itemWarehouseRepo;

    @Autowired
    ItemWarehouseCustomRepo itemWarehouseCustomRepo;

    @Autowired
    ItemWarehouseHistoryCustomRepo itemWarehouseHistoryCustomRepo;

    @Autowired
    LotTransactionRepo lotTransactionRepo;

    @Autowired
    LotTransactionCustomRepo lotTransactionCustomRepo;

    @Autowired
    InvTransactionCustomRepo invTransactionCustomRepo;

    @Autowired
    LotMasterRepo lotMasterRepo;

    @Autowired
    LotMasterCustomRepo lotMasterCustomRepo;

    @Autowired
    LotHistoryCustomRepo lotHistoryCustomRepo;

    @Autowired
    CodeGeneratorService codeGeneratorService;

    @Autowired
    ItemExchangeService itemExchangeService;

    @Autowired
    SupportService supportService;

    @Autowired
    protected AbstractCalculationStrategy(TenantManager tenantManager) {
        this.dataSource = tenantManager.getCurrentDataSource();
    }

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

    protected Map<Long, LotMasterDTO> getLotMasterDTOByLongMap(
            RequestContext context,
            Set<Long> lotIds,
            Set<Long> itemIds,
            Set<Long> siteIds,
            Set<Long> warehouseIds
    ) {
        return lotMasterRepo.getLotMasterDTOsBy(
                context.getCompanyId(), lotIds, itemIds, siteIds, warehouseIds, ApplicationConstants.ENTITY_ACTIVE
        ).collect(Collectors.toMap(
                LotMasterDTO::getId,
                dto -> dto
        ));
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
        return itemRepo
                .getItemDTOByIds(context.getCompanyId(), itemIds)
                .collect(Collectors.toMap(
                        XDPBaseDTO::getId,
                        it -> it
                ));
    }

}
