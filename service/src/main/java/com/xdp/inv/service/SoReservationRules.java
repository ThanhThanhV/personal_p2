package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;

import java.util.Objects;

import static com.xdp.scm_inv.sdk.utils.CommonUtils.hasWarehouseLocation;
import static com.xdp.scm_inv.sdk.utils.StringUtils.displayOrPlaceholder;
import static com.xdp.scm_inv.sdk.utils.StringUtils.isNotBlank;

/** Guard thuần cho giữ SO cấp kho; dùng trước khóa và kiểm lại bằng snapshot mới dưới khóa trước ghi batch. */
public final class SoReservationRules {
    private SoReservationRules() {
    }

    public static void validate(BaseTransactionDTO row, ItemDTO item, SiteDTO site, WarehouseDTO warehouse) {
        if (site != null && !Objects.equals(site.getStatus(), ApplicationConstants.STATUS_ACTIVE)) {
            throw new BusinessException(ValidationCode.so_reservation_site_inactive,
                    row.getHeaderCode(), row.getCode(), row.getItemCode(), item == null ? "—" : item.getName(),
                    site.getCode(), site.getName(), row.getWarehouseCode());
        }

        if (item == null || site == null || warehouse == null
                || !Objects.equals(item.getCode(), row.getItemCode())
                || !Objects.equals(site.getCode(), row.getSiteCode())
                || !Objects.equals(warehouse.getCode(), row.getWarehouseCode())
                || !Objects.equals(warehouse.getSiteId(), site.getId())
                || !Objects.equals(item.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                || !Objects.equals(site.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                || !Objects.equals(warehouse.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                || ApplicationConstants.ItemType.isNonInventory(item.getItemType())) {
            throw new BusinessException(ValidationCode.so_reservation_scope_invalid,
                    row.getHeaderCode(), row.getCode(), displayOrPlaceholder(row.getItemCode()),
                    item == null ? "—" : item.getName(), row.getSiteCode(), site == null ? "—" : site.getName(),
                    row.getWarehouseCode(), warehouse == null ? "—" : warehouse.getName(),
                    warehouse == null ? "—" : displayOrPlaceholder(warehouse.getSiteCode()));
        }
        // API giữ SO lấy tồn cấp kho; dữ liệu thuộc cấp khác không được normalize thành tồn cấp kho.
        // Không dùng Site.isLocation/maxLocationType để suy ra thiếu tồn hoặc sửa dữ liệu truyền vào.
        if (hasWarehouseLocation(row.getLocationId(), row.getLocationCode(), warehouse.getCode())) {
            throw new BusinessException(ValidationCode.so_reservation_stock_missing,
                    row.getHeaderCode(), row.getCode(), item.getCode(), item.getName(), site.getCode(), site.getName(),
                    warehouse.getCode(), warehouse.getName(), item.getUnit(), row.getQuantity(), row.getUnit());
        }
        if (row.getId() == null || row.getId() <= 0 || row.getHeaderId() == null || row.getHeaderId() <= 0
                || !isNotBlank(row.getHeaderCode()) || !isNotBlank(row.getCode()) || !isNotBlank(row.getUnit())
                || row.getQuantity() == null || row.getQuantity().signum() <= 0) {
            throw new BusinessException(ValidationCode.so_reservation_line_invalid,
                    row.getHeaderCode(), row.getCode(), item.getCode(), item.getName(), site.getCode(),
                    warehouse.getCode(), row.getQuantity(), row.getUnit());
        }
    }
}
