package com.xdp.inv.service.support;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.search.InvAuditSearch;
import com.xdp.inv.dto.search.WarehouseSearch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.client.WarehouseLocationClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Resolves FE business codes to persistence IDs without querying per row.
 */
@Service
@RequiredArgsConstructor
public class EntityReferenceResolver {

    private final ItemClient itemClient;
    private final SiteClient siteClient;
    private final WarehouseClient warehouseClient;
    private final WarehouseLocationClient warehouseLocationClient;
    private static final Long DEFAULT_LONG = -1L;

    public void resolve(RequestContext context, BasicSearch search) {
        if (hasCode(search.getItemCode())) {
            ItemDTO item = itemClient.getMapByCodes(context, Set.of(search.getItemCode()))
                    .get(search.getItemCode());
            Long itemId = item == null ? null : item.getId();
            search.setItemId(itemId);

            if (itemId != null) {
                Set<Long> itemIds = search.getItemIds() == null
                        ? new HashSet<>()
                        : new HashSet<>(search.getItemIds());

                itemIds.remove(DEFAULT_LONG);
                itemIds.add(itemId);

                search.setItemIds(itemIds);
            }
        }
        if (hasCode(search.getSiteCode())) {
            SiteDTO site = siteClient.getMapByCodes(context, Set.of(search.getSiteCode()))
                    .get(search.getSiteCode());
            search.setSiteId(site == null ? null : site.getId());
        }
        if (hasCode(search.getWarehouseCode())) {
            search.setWarehouseId(resolveWarehouseId(context, search.getWarehouseCode()));
        }
        if (hasCode(search.getLocationCode())) {
            WarehouseLocationDTO location = warehouseLocationClient
                    .getMapByCodes(context, Set.of(search.getLocationCode()))
                    .get(search.getLocationCode());
            search.setLocationId(location == null ? null : location.getId());
        }
    }

    public Long resolveWarehouseId(RequestContext context, String code) {
        if (!hasCode(code)) {
            return -1L;
        }
        WarehouseDTO warehouse = warehouseClient.getMapByCodes(context, Set.of(code)).get(code);
        return warehouse == null ? null : warehouse.getId();
    }

    public void resolve(RequestContext context, InvAuditSearch search) {
        if (hasCode(search.getSiteCode())) {
            SiteDTO site = siteClient.getMapByCodes(context, Set.of(search.getSiteCode()))
                    .get(search.getSiteCode());
            search.setSiteId(site == null ? null : site.getId());
        }
        if (hasCode(search.getWarehouseCode())) {
            search.setWarehouseId(resolveWarehouseId(context, search.getWarehouseCode()));
        }
    }

    public void resolve(RequestContext context, WarehouseSearch search) {
        if (search == null) {
            return;
        }
        var siteCodes = search.resolveSiteCodes();
        if (!siteCodes.isEmpty()) {
            search.setSiteIds(siteClient.getMapByCodes(context, siteCodes).values().stream()
                    .map(SiteDTO::getId)
                    .collect(Collectors.toSet()));
        }
    }

    private boolean hasCode(String code) {
        return StringUtils.isNotBlank(code) && !Objects.equals(code, "#");
    }

    /**
     * Code always wins. An existing ID is used only when its code is absent.
     */
    public void resolve(InvTransactionDTO transaction, RefTransactionResponse references) {
        ItemDTO item = null;
        if (StringUtils.isNotBlank(transaction.getItemCode())) {
            item = references.getItemDTOMap().get(transaction.getItemCode());
            transaction.setItemId(item == null ? null : item.getId());
        }

        SiteDTO site = null;
        if (StringUtils.isNotBlank(transaction.getSiteCode())) {
            site = references.getSiteDTOMap().get(transaction.getSiteCode());
            transaction.setSiteId(site == null ? null : site.getId());
        }

        WarehouseDTO warehouse = null;
        if (StringUtils.isNotBlank(transaction.getWarehouseCode())) {
            warehouse = references.getWarehouseDTOMap().get(transaction.getWarehouseCode());
            transaction.setWarehouseId(warehouse == null ? null : warehouse.getId());
        }

        validateRequiredReferences(transaction);
        resolveLocation(transaction, warehouse, references);

        if (StringUtils.isNotBlank(transaction.getLotCode())) {
            LotMasterDTO lot = references.getLotMasterDTOMap().get(transaction.getLotCode());
            transaction.setLotId(lot == null ? null : lot.getId());
        }
    }

    private void validateRequiredReferences(InvTransactionDTO transaction) {
        if (transaction.getItemId() == null) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_item_code);
        }
        if (transaction.getSiteId() == null) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_site_code);
        }
        if (transaction.getWarehouseId() == null) {
            throw new BusinessException(ValidationCode.inv_header_validate_required_warehouse_code);
        }
    }

    private void resolveLocation(
            InvTransactionDTO transaction,
            WarehouseDTO warehouse,
            RefTransactionResponse references
    ) {
        if (StringUtils.isBlank(transaction.getLocationCode())) {
            return;
        }
        if (warehouse != null
                && Objects.equals(transaction.getLocationCode(), warehouse.getCode())) {
            transaction.setLocationId(null);
            return;
        }

        WarehouseLocationDTO location =
                references.getWarehouseLocationDTOMap().get(transaction.getLocationCode());
        transaction.setLocationId(location == null ? null : location.getId());
    }
}
