package com.xdp.inv.service.support;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.service.ConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.WarehouseType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Set;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode.*;

/** Pham vi kiem ke dung cung quy tac vi tri la va cap kho nhu giao dich nhap/xuat. */
@Component
@RequiredArgsConstructor
public class AuditStorageValidator {
    private final MdInventoryCatalog mdCatalog;
    private final ConfigService configService;

    public void validatePricingScope(RequestContext context) {
        configService.isCompany(context);
    }

    public Storage resolve(RequestContext context, String siteCode, Long siteId,
                           String warehouseCode, Long warehouseId, String locationCode, Long locationId) {
        // Kiểm kê Web/Mobile dùng chung guard cấu hình trước khi tạo/cập nhật phạm vi dữ liệu.
        validatePricingScope(context);
        if ((!present(siteCode) && siteId == null)
                || (!present(warehouseCode) && warehouseId == null)
                || (siteId != null && siteId <= 0)
                || (warehouseId != null && warehouseId <= 0)
                || (locationId != null && locationId <= 0)) {
            throw new BusinessException(inv_audit_validate_storage);
        }
        // UI uu tien ID; code chi dung de tim khi thieu ID, neu co ca hai thi phai cung mot ban ghi.
        SiteDTO site = siteId != null ? mdCatalog.sitesByIds(context, Set.of(siteId)).get(siteId)
                : mdCatalog.sitesByCodes(context, Set.of(siteCode)).get(siteCode);
        if (site == null) {
            throw new BusinessException(site_validate_not_found_id, siteId);
        }
        WarehouseDTO warehouse = warehouseId != null
                ? mdCatalog.warehousesByIds(context, Set.of(warehouseId)).get(warehouseId)
                : mdCatalog.warehousesByCodes(context, Set.of(warehouseCode)).get(warehouseCode);
        if (warehouse == null) {
            throw new BusinessException(transaction_validate_not_found_warehouse);
        }
        if ((present(siteCode) && !Objects.equals(siteCode, site.getCode()))
                || (present(warehouseCode) && !Objects.equals(warehouseCode, warehouse.getCode()))) {
            throw new BusinessException(inv_audit_validate_storage);
        }
        if (!Objects.equals(warehouse.getSiteId(), site.getId())) {
            throw new BusinessException(warehouse_validate_not_equals_site_id);
        }
        WarehouseLocationDTO location = null;
        if (present(locationCode) || locationId != null) {
            location = locationId != null ? mdCatalog.locationsByIds(context, Set.of(locationId)).get(locationId)
                    : mdCatalog.physicalLocationsByCodes(context, Set.of(locationCode)).get(locationCode);
            if (location == null) {
                throw new BusinessException(warehouse_location_validate_not_found);
            }
            if (present(locationCode) && !Objects.equals(locationCode, location.getCode())) {
                throw new BusinessException(inv_audit_validate_storage);
            }
        }
        if (!Boolean.TRUE.equals(site.getIsLocation())) {
            if (location != null) throw new BusinessException(warehouse_location_validate_site_use_warehouse);
        } else {
            if (location == null || Objects.equals(location.getCode(), warehouse.getCode())
                    || location.getLevel() == null || location.getLevel() <= 0) {
                throw new BusinessException(warehouse_location_validate_required);
            }
            if (!Objects.equals(location.getWarehouseId(), warehouse.getId())) {
                throw new BusinessException(warehouse_location_validate_not_belong_warehouse);
            }
            if (!Boolean.TRUE.equals(location.getIsLeaf())) {
                throw new BusinessException(warehouse_location_validate_invalid_leaf);
            }
            if (present(warehouse.getMaxLocationType())
                    && !WarehouseType.fromValue(warehouse.getMaxLocationType()).allowType(WarehouseType.fromValue(location.getType()))) {
                throw new BusinessException(warehouse_validate_invalid_type_site_used, warehouse.getMaxLocationType());
            }
        }
        return new Storage(site.getId(), warehouse.getId(), location == null ? null : location.getId());
    }

    private boolean present(String value) { return value != null && !value.isBlank(); }

    public record Storage(Long siteId, Long warehouseId, Long locationId) { }
}
