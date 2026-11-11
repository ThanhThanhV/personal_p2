package com.xdp.inv.handler.transaction.transfer;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Chuẩn hóa nguồn TRANSFER từ lot trước khi tải reference và lấy Redis lock.
 * Lot là dữ liệu gốc; dữ liệu nguồn do FE/import truyền chỉ dùng để đối chiếu,
 * không được phép âm thầm đổi item hoặc bucket tồn kho của lot.
 */
@Component
@RequiredArgsConstructor
public class TransferLotSourceResolver {

    private final LotMasterRepo lotMasterRepo;
    private final MdInventoryCatalog mdCatalog;

    public boolean resolveBatch(
            RequestContext context,
            List<InvTransactionDTO> rows,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> messages
    ) {
        List<InvTransactionDTO> selected = rows.stream().filter(Objects::nonNull)
                .filter(row -> row.getLotId() != null || ObjectUtils.isNotEmpty(row.getLotCode()))
                .toList();
        Map<String, ItemDTO> requestedByCode = mdCatalog.validationItemsByCodes(context,
                keys(selected, InvTransactionDTO::getItemCode));
        Map<Long, ItemDTO> requestedById = mdCatalog.validationItemsByIds(context,
                keys(selected.stream().filter(row -> ObjectUtils.isEmpty(row.getItemCode())).toList(),
                        InvTransactionDTO::getItemId));
        List<InvTransactionDTO> pending = new ArrayList<>();
        for (InvTransactionDTO row : selected) {
            ItemDTO requested = ObjectUtils.isNotEmpty(row.getItemCode())
                    ? requestedByCode.get(row.getItemCode())
                    : row.getItemId() == null ? null : requestedById.get(row.getItemId());
            if (requested != null && Objects.equals(requested.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                    && !Boolean.TRUE.equals(requested.getLotManaged())) {
                row.setLotId(null);
                row.setLotCode(null);
            } else {
                pending.add(row);
            }
        }
        if (pending.isEmpty()) {
            return true;
        }
        Long companyId = context.getCompanyId();
        Set<Long> lotIds = keys(pending, InvTransactionDTO::getLotId);
        Set<String> lotCodes = keys(pending, InvTransactionDTO::getLotCode);
        Map<Long, LotMaster> lotsById = lotIds.isEmpty() ? Map.of()
                : lotMasterRepo.findAllByCompanyIdAndIdIn(companyId, lotIds).stream()
                        .collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        Map<String, LotMaster> lotsByCode = lotCodes.isEmpty() ? Map.of()
                : lotMasterRepo.findAllByCompanyIdAndCodeIn(companyId, lotCodes).stream()
                        .collect(Collectors.toMap(LotMaster::getCode, Function.identity()));
        List<LotMaster> lots = new ArrayList<>(lotsById.values());
        lots.addAll(lotsByCode.values());
        lots.removeIf(lot -> !Objects.equals(lot.getStatus(), ApplicationConstants.STATUS_ACTIVE));
        // Nạp danh mục nguồn một lần trước vòng kiểm tra dòng; ID dùng để giữ bucket Inventory.
        Map<Long, ItemDTO> items = mdCatalog.validationItemsByIds(context, keys(lots, LotMaster::getItemId));
        Map<Long, SiteDTO> sites = mdCatalog.sitesByIds(context, keys(lots, LotMaster::getSiteId));
        Map<Long, WarehouseDTO> warehouses = mdCatalog.warehousesByIds(context, keys(lots, LotMaster::getWarehouseId));
        Set<Long> locationIds = keys(lots, LotMaster::getLocationId);
        locationIds.remove(0L);
        Map<Long, WarehouseLocationDTO> locations = mdCatalog.locationsByIds(context, locationIds);
        boolean valid = true;
        for (InvTransactionDTO row : pending) {
            valid &= resolveRow(row, showError, messages, lotsById, lotsByCode, items, sites, warehouses, locations);
        }
        return valid;
    }

    private boolean resolveRow(
            InvTransactionDTO row, boolean showError, Map<Long, List<InfoMessageDTO>> messages,
            Map<Long, LotMaster> lotsById, Map<String, LotMaster> lotsByCode,
            Map<Long, ItemDTO> items, Map<Long, SiteDTO> sites, Map<Long, WarehouseDTO> warehouses,
            Map<Long, WarehouseLocationDTO> locations) {
        Long checkId = row.getCheckId() != null
                ? row.getCheckId()
                : row.getId() != null ? row.getId() : SnowflakeId.getInstance().nextId();
        row.setCheckId(checkId);

        LotMaster byId = row.getLotId() == null ? null
                : lotsById.get(row.getLotId());
        LotMaster byCode = ObjectUtils.isEmpty(row.getLotCode()) ? null
                : lotsByCode.get(row.getLotCode());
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

        ItemDTO item = lot.getItemId() == null ? null : items.get(lot.getItemId());
        SiteDTO site = lot.getSiteId() == null ? null : sites.get(lot.getSiteId());
        WarehouseDTO warehouse = lot.getWarehouseId() == null ? null : warehouses.get(lot.getWarehouseId());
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

        WarehouseLocationDTO location = null;
        if (Boolean.TRUE.equals(site.getIsLocation())) {
            if (lot.getLocationId() == null) {
                return sourceMismatch(showError, messages, checkId, "location");
            }
            location = locations.get(lot.getLocationId());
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

    private static <T, K> Set<K> keys(List<T> values, Function<T, K> key) {
        return values.stream().map(key).filter(Objects::nonNull).collect(Collectors.toSet());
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
