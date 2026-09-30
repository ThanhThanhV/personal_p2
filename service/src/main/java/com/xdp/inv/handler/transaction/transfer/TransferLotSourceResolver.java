package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Chuẩn hóa nguồn TRANSFER từ lot trước khi tải reference và lấy Redis lock.
 * Lot là dữ liệu gốc; dữ liệu nguồn do FE/import truyền chỉ dùng để đối chiếu,
 * không được phép âm thầm đổi item hoặc bucket tồn kho của lot.
 */
@Component
@RequiredArgsConstructor
public class TransferLotSourceResolver {

    private final LotMasterRepo lotMasterRepo;
    private final ItemRepo itemRepo;
    private final SiteRepo siteRepo;
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;

    public boolean resolve(
            RequestContext context,
            InvTransactionDTO row,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> messages
    ) {
        if (row == null || (row.getLotId() == null && ObjectUtils.isEmpty(row.getLotCode()))) {
            return true;
        }
        // Khi caller da chon Item khong quan ly lo, lo cu tren form/import
        // khong duoc doi bucket nguon hoac chan buoc tu phan bo theo pricingMethod.
        // Payload chi co lot van duoc resolve nguon theo contract hien huu.
        Item requestedItem = ObjectUtils.isNotEmpty(row.getItemCode())
                ? itemRepo.findByCompanyIdAndCode(context.getCompanyId(), row.getItemCode()).orElse(null)
                : row.getItemId() == null ? null
                : itemRepo.findByCompanyIdAndId(context.getCompanyId(), row.getItemId()).orElse(null);
        if (requestedItem != null
                && Objects.equals(requestedItem.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                && !Boolean.TRUE.equals(requestedItem.getLotManaged())) {
            row.setLotId(null);
            row.setLotCode(null);
            return true;
        }
        Long checkId = row.getCheckId() != null
                ? row.getCheckId()
                : row.getId() != null ? row.getId() : SnowflakeId.getInstance().nextId();
        row.setCheckId(checkId);

        LotMaster byId = row.getLotId() == null ? null
                : lotMasterRepo.getById(context.getCompanyId(), row.getLotId()).orElse(null);
        LotMaster byCode = ObjectUtils.isEmpty(row.getLotCode()) ? null
                : lotMasterRepo.findByCompanyIdAndCode(context.getCompanyId(), row.getLotCode()).orElse(null);
        if (row.getLotId() != null && ObjectUtils.isNotEmpty(row.getLotCode())
                && (byId == null || byCode == null || !Objects.equals(byId.getId(), byCode.getId()))) {
            return error(showError, messages, checkId, "lot",
                    ApplicationConstants.ValidationCode.lot_master_validate_reference_mismatch);
        }
        LotMaster lot = byId != null ? byId : byCode;
        if (lot == null || !Objects.equals(lot.getStatus(), ApplicationConstants.STATUS_ACTIVE)) {
            return error(showError, messages, checkId, "lot",
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found);
        }

        Item item = itemRepo.findByCompanyIdAndId(context.getCompanyId(), lot.getItemId()).orElse(null);
        Site site = siteRepo.findByCompanyIdAndId(context.getCompanyId(), lot.getSiteId()).orElse(null);
        Warehouse warehouse = warehouseRepo.findByCompanyIdAndId(
                context.getCompanyId(), lot.getWarehouseId()).orElse(null);
        if (item == null || site == null || warehouse == null
                || !Objects.equals(item.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                || !Objects.equals(site.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                || !Objects.equals(warehouse.getStatus(), ApplicationConstants.STATUS_ACTIVE)) {
            return error(showError, messages, checkId, "lot",
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found);
        }
        if (!Objects.equals(warehouse.getSiteId(), site.getId())) {
            return sourceMismatch(showError, messages, checkId, "warehouse");
        }

        WarehouseLocation location = null;
        if (Boolean.TRUE.equals(site.getIsLocation())) {
            if (lot.getLocationId() == null) {
                return sourceMismatch(showError, messages, checkId, "location");
            }
            location = warehouseLocationRepo.findByCompanyIdAndId(
                    context.getCompanyId(), lot.getLocationId()).orElse(null);
            if (location == null
                    || !Objects.equals(location.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                    || !Boolean.TRUE.equals(location.getIsLeaf())
                    || !Objects.equals(location.getWarehouseId(), warehouse.getId())) {
                return sourceMismatch(showError, messages, checkId, "location");
            }
        } else if (lot.getLocationId() != null && lot.getLocationId() != 0L) {
            // Dữ liệu vị trí không được coi là tồn cấp kho. Nếu cấu hình site
            // đang dùng kho nhưng lot vẫn mang location legacy thì phải sửa dữ
            // liệu, không được âm thầm cộng/điều chuyển lot đó ở bucket kho.
            return sourceMismatch(showError, messages, checkId, "location");
        }

        if (!matches(row.getItemId(), item.getId()) || !matches(row.getItemCode(), item.getCode())) {
            return sourceMismatch(showError, messages, checkId, "item");
        }
        if (!matches(row.getSiteId(), site.getId()) || !matches(row.getSiteCode(), site.getCode())) {
            return sourceMismatch(showError, messages, checkId, "site");
        }
        if (!matches(row.getWarehouseId(), warehouse.getId())
                || !matches(row.getWarehouseCode(), warehouse.getCode())) {
            return sourceMismatch(showError, messages, checkId, "warehouse");
        }
        if (location != null && (!matches(row.getLocationId(), location.getId())
                || !matches(row.getLocationCode(), location.getCode()))) {
            return sourceMismatch(showError, messages, checkId, "location");
        }
        if (location == null && (row.getLocationId() != null
                || (ObjectUtils.isNotEmpty(row.getLocationCode())
                && !Objects.equals(row.getLocationCode(), warehouse.getCode())))) {
            return sourceMismatch(showError, messages, checkId, "location");
        }

        row.setLotId(lot.getId());
        row.setLotCode(lot.getCode());
        row.setItemId(item.getId());
        row.setItemCode(item.getCode());
        row.setItemName(item.getName());
        row.setSiteId(site.getId());
        row.setSiteCode(site.getCode());
        row.setSiteName(site.getName());
        row.setWarehouseId(warehouse.getId());
        row.setWarehouseCode(warehouse.getCode());
        row.setWarehouseName(warehouse.getName());
        row.setLocationId(location != null ? location.getId() : null);
        row.setLocationCode(location != null ? location.getCode() : null);
        row.setLocationName(location != null ? location.getName() : null);
        row.setLocationType(location != null ? location.getType() : warehouse.getType());
        if (ObjectUtils.isEmpty(row.getUnit())) {
            row.setUnit(item.getUnit());
        }
        return true;
    }

    private boolean sourceMismatch(
            boolean showError, Map<Long, List<InfoMessageDTO>> messages,
            Long checkId, String field
    ) {
        return error(showError, messages, checkId, field,
                ApplicationConstants.ValidationCode.lot_master_validate_source_mismatch, field);
    }

    private boolean error(
            boolean showError, Map<Long, List<InfoMessageDTO>> messages, Long checkId,
            String field, ApplicationConstants.ValidationCode code, Object... args
    ) {
        ValidateUtils.handleInfoMessages(showError, messages, checkId, field, code, args);
        return false;
    }

    private boolean matches(Long supplied, Long canonical) {
        return supplied == null || Objects.equals(supplied, canonical);
    }

    private boolean matches(String supplied, String canonical) {
        return ObjectUtils.isEmpty(supplied) || Objects.equals(supplied, canonical);
    }
}
