package com.xdp.inv.service.support;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.search.InvAuditSearch;
import com.xdp.inv.dto.search.WarehouseSearch;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

import java.util.Objects;

/** Resolves FE business codes to persistence IDs without querying per row. */
@Service
@RequiredArgsConstructor
public class EntityReferenceResolver {

    private final SiteRepo siteRepo;
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;

    public void resolve(long companyId, BasicSearch search) {
        if (hasCode(search.getSiteCode())) {
            search.setSiteId(siteRepo.findByCompanyIdAndCode(companyId, search.getSiteCode())
                    .map(site -> site.getId())
                    .orElse(null));
        }
        if (hasCode(search.getWarehouseCode())) {
            search.setWarehouseId(resolveWarehouseId(companyId, search.getWarehouseCode()));
        }
        if (hasCode(search.getLocationCode())) {
            search.setLocationId(warehouseLocationRepo
                    .findByCompanyIdAndCode(companyId, search.getLocationCode())
                    .map(location -> location.getId())
                    .orElse(null));
        }
    }

    public Long resolveWarehouseId(long companyId, String code) {
        if (!hasCode(code)) {
            return -1L;
        }
        return warehouseRepo.findByCompanyIdAndCode(companyId, code)
                .map(warehouse -> warehouse.getId())
                .orElse(null);
    }

    public void resolve(long companyId, InvAuditSearch search) {
        if (hasCode(search.getSiteCode())) {
            search.setSiteId(siteRepo.findByCompanyIdAndCode(companyId, search.getSiteCode())
                    .map(site -> site.getId())
                    .orElse(null));
        }
        if (hasCode(search.getWarehouseCode())) {
            search.setWarehouseId(warehouseRepo.findByCompanyIdAndCode(companyId, search.getWarehouseCode())
                    .map(warehouse -> warehouse.getId())
                    .orElse(null));
        }
    }

    public void resolve(long companyId, WarehouseSearch search) {
        if (search == null) {
            return;
        }
        var siteCodes = search.resolveSiteCodes();
        if (!siteCodes.isEmpty()) {
            try (var sites = siteRepo.findByCompanyIdAndCodeIn(companyId, siteCodes)) {
                search.setSiteIds(sites.map(site -> site.getId()).collect(java.util.stream.Collectors.toSet()));
            }
        }
    }

    private boolean hasCode(String code) {
        return StringUtils.isNotBlank(code) && !Objects.equals(code, "#");
    }

    /** Code always wins. An existing ID is used only when its code is absent. */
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
