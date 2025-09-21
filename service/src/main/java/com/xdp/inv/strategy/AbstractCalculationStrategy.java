package com.xdp.inv.strategy;

import com.xdp.inv.dto.ItemSiteDTO;
import com.xdp.inv.dto.ItemWarehouseDTO;
import com.xdp.inv.dto.LotTransactionDTO;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.CodeGeneratorService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;

import javax.sql.DataSource;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class AbstractCalculationStrategy {

    @Autowired
    DataSource dataSource;

    @Autowired
    InvTransactionRepo invTransactionRepo;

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
    LotMasterCustomRepo lotMasterCustomRepo;

    @Autowired
    LotHistoryCustomRepo lotHistoryCustomRepo;

    @Autowired
    CodeGeneratorService codeGeneratorService;

    // ================== COMMON UTILS ==================

    protected String generateCode(RequestContext context, Map<String, Object> request) {
        try {
            return codeGeneratorService.generateCode(context, "Lot", null, request);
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
                .stream()
                .collect(Collectors.toMap(
                        lt -> StringUtils.buildMultiKey(lt.getUnit(), lt.getItemId(), lt.getSiteId()),
                        lt -> MapperUtils.copy(lt, new LotTransactionDTO()),
                        (oldVal, newVal) -> newVal.getCreateDate().after(oldVal.getCreateDate()) ? newVal : oldVal
                ));
    }

    protected Map<String, ItemWarehouseDTO> getItemWarehouseDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> itemIds,
            Set<String> units
    ) {
        return itemWarehouseRepo
                .getItemWareHouseDTOsBy(context.getCompanyId(), siteIds, warehouseIds, itemIds, units)
                .stream()
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));
    }

    protected Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> itemIds,
            Set<String> units
    ) {
        return itemSiteRepo
                .getItemSiteDTOsBy(context.getCompanyId(), siteIds, itemIds, units)
                .stream()
                .collect(Collectors.toMap(
                        is -> StringUtils.buildMultiKey(is.getUnit(), is.getItemId(), is.getSiteId()),
                        is -> is
                ));
    }

}
