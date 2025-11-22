package com.xdp.inv.service;

import com.xdp.inv.dto.request.UpdateItemCostRequest;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ItemSiteService {

    final ItemSiteRepo itemSiteRepo;
    private final ItemSiteCustomRepo itemSiteCustomRepo;
    private final TenantManager tenantManager;

    public Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> itemIds
    ) {
        return getBaseItemSiteDTOByMap(context, siteIds, itemIds);
    }

    public Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<Long> itemIds
    ) {
        return getBaseItemSiteDTOByMap(context, Set.of(-1L), itemIds);
    }

    private Map<String, ItemSiteDTO> getBaseItemSiteDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> itemIds
    ) {
        Set<Long> defaultValues = Set.of(-1L);

        siteIds = ObjectUtils.isEmpty(siteIds) ? defaultValues : siteIds;
        itemIds = ObjectUtils.isEmpty(itemIds) ? defaultValues : itemIds;

        return itemSiteRepo
                .getItemSiteDTOsBy(context.getCompanyId(), siteIds, itemIds)
                .collect(Collectors.toMap(
                        is -> StringUtils.buildMultiKey(is.getUnit(), is.getItemId(), is.getSiteId()),
                        is -> is
                ));
    }

    /**
     * update standCost ItemSite
     *
     * @param context
     * @param requests
     */
    public void updateCost(RequestContext context, List<UpdateItemCostRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            log.warn("No cost update requests provided");
            return;
        }
        Connection connection = null;
        try {
            // Set tenant context
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            connection = DataSourceUtils.getConnection(tenantManager.getCurrentDataSource());
            connection.setAutoCommit(false);
            log.info("Starting batch update cost for {} items", requests.size());
            itemSiteCustomRepo.batchUpdateCost(connection, context, requests);
            connection.commit();
            log.info("Successfully updated cost for {} items", requests.size());
        } catch (Exception e) {
            log.error("Failed to update ItemSite cost", e);

            // Rollback on error
            if (connection != null) {
                try {
                    connection.rollback();
                    log.info("Transaction rolled back");
                } catch (Exception rollbackEx) {
                    log.error("Failed to rollback transaction", rollbackEx);
                }
            }

            throw new BusinessException("1997", "Failed to update ItemSite cost: " + e.getMessage());

        } finally {
            // Release connection
            if (connection != null) {
                DataSourceUtils.releaseConnection(connection, tenantManager.getCurrentDataSource());
            }
        }
    }

}