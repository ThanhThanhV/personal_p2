package com.xdp.inv.service.support;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.ConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.WarehouseType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode.*;

/** Pham vi kiem ke dung cung quy tac vi tri la va cap kho nhu giao dich nhap/xuat. */
@Component
@RequiredArgsConstructor
public class AuditStorageValidator {
    private final SiteService sites;
    private final WarehouseRepo warehouses;
    private final WarehouseLocationRepo locations;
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
        Site site = siteId != null ? sites.findById(context, siteId) : sites.findByCode(context, siteCode);
        Warehouse warehouse = (warehouseId != null
                ? warehouses.findByCompanyIdAndId(context.getCompanyId(), warehouseId)
                : warehouses.findByCompanyIdAndCode(context.getCompanyId(), warehouseCode))
                .orElseThrow(() -> new BusinessException(transaction_validate_not_found_warehouse));
        if ((present(siteCode) && !Objects.equals(siteCode, site.getCode()))
                || (present(warehouseCode) && !Objects.equals(warehouseCode, warehouse.getCode()))) {
            throw new BusinessException(inv_audit_validate_storage);
        }
        if (!Objects.equals(warehouse.getSiteId(), site.getId())) {
            throw new BusinessException(warehouse_validate_not_equals_site_id);
        }
        WarehouseLocation location = null;
        if (present(locationCode) || locationId != null) {
            location = (locationId != null
                    ? locations.findByCompanyIdAndId(context.getCompanyId(), locationId)
                    : locations.findByCompanyIdAndCode(context.getCompanyId(), locationCode))
                    .orElseThrow(() -> new BusinessException(warehouse_location_validate_not_found));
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
