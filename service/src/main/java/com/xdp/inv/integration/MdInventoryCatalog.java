package com.xdp.inv.integration;

import com.xdp.inv.dto.response.LocationResolved;

import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.request.StorageRequests;
import com.xdp.md.sdk.dto.request.ItemRequests;
import com.xdp.md.sdk.dto.request.CategoryRequests;
import com.xdp.md.sdk.dto.record.ItemRecords;
import com.xdp.md.sdk.dto.record.CategoryRecords;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.PricingMethod;
import com.xdp.scm_inv.sdk.dto.InventoryDimensionDTO;
import com.xdp.scm_inv.sdk.dto.InventoryMovementDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.utils.ApplicationConstants.StoragePermission;
import com.xdp.md.sdk.utils.ApplicationConstants.StorageRole;
import lombok.RequiredArgsConstructor;
import lombok.Getter;
import org.springframework.stereotype.Service;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Tra danh mục bằng SDK MD theo lô; ID đã được giữ nguyên khi chuyển dữ liệu. */
@Service
@RequiredArgsConstructor
public class MdInventoryCatalog {

    private static final int ITEM_LIMIT = 500;
    private static final int STORAGE_LIMIT = 1000;
    private static final int CATEGORY_LIMIT = 1000;

    private final CategorySharedService categorySharedService;
    private final ItemSharedService itemSharedService;
    private final SiteSharedService siteSharedService;
    private final WarehouseSharedService warehouseSharedService;
    private final WarehouseLocationSharedService warehouseLocationSharedService;

    public List<SiteDTO> allSites(RequestContext context) {
        return siteSharedService.list(context.getCompanyId(), context.getRequester(), StorageRequests.SearchRequest.all());
    }

    /** Báo cáo cũ cần tập danh mục đầy đủ; duyệt từng trang MD, không cache tại Kho. */
    public List<ItemDTO> allItems(RequestContext context) {
        List<ItemDTO> result = new ArrayList<>();
        for (int page = 0; ; page++) {
            ItemRecords.PageRecord rows = itemSharedService.searchV2(context.getCompanyId(), context.getRequester(),
                    new ItemRequests.SearchRequest(null, -1, null, null, null, page, 200));
            result.addAll(rows.content());
            if (result.size() >= rows.total()) return result;
            if (rows.content().isEmpty()) throw new BusinessException(ValidationCode.request_invalid);
        }
    }

    public List<CategoryDetailsDTO> allCategories(RequestContext context) {
        List<CategoryDetailsDTO> result = new ArrayList<>();
        for (int page = 0; ; page++) {
            CategoryRecords.PageRecord rows = categorySharedService.search(context.getCompanyId(), context.getRequester(),
                    new CategoryRequests.SearchRequest(null, null, -1, page, 1000, "md-service"));
            result.addAll(rows.content());
            if (result.size() >= rows.total()) return result;
            if (rows.content().isEmpty()) throw new BusinessException(ValidationCode.request_invalid);
        }
    }

    public boolean hasActiveStockItemsWithPricingMethod(RequestContext context, String pricingMethod) {
        for (int page = 0; ; page++) {
            ItemRecords.PageRecord rows = itemSharedService.searchV2(context.getCompanyId(), context.getRequester(),
                    new ItemRequests.SearchRequest(null, 1, null, null, null, page, 200,
                            null, null, Set.of(pricingMethod), null));
            if (rows.content().stream().anyMatch(item -> Boolean.TRUE.equals(item.getStock()))) return true;
            if ((long) (page + 1) * 200 >= rows.total()) return false;
            if (rows.content().isEmpty()) throw new BusinessException(ValidationCode.request_invalid);
        }
    }

    /** Chỉ truyền tập ID để chọn nhánh giá, không đưa danh mục vào JOIN của báo cáo cũ. */
    public Set<Long> averageCostItemIds(Collection<ItemDTO> items) {
        return costItemIds(items, true);
    }

    public Set<Long> otherCostItemIds(Collection<ItemDTO> items) {
        return costItemIds(items, false);
    }

    private Set<Long> costItemIds(Collection<ItemDTO> items, boolean average) {
        Set<Long> result = new HashSet<>();
        for (ItemDTO item : items) {
            String pricingMethod = item.getPricingMethod();
            if (pricingMethod != null && average == PricingMethod.MOVING_AVERAGE.name().equals(pricingMethod)) {
                result.add(item.getId());
            }
        }
        // Collection không rỗng để câu IN luôn bind được, không biến tập rỗng thành bỏ bộ lọc.
        return result.isEmpty() ? Set.of(0L) : result;
    }

    public Map<Long, ItemDTO> itemsByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, ITEM_LIMIT,
                batch -> itemSharedService.findMapByIds(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, ItemDTO> itemsByCodes(RequestContext context, Set<String> codes) {
        return batches(codes, ITEM_LIMIT,
                batch -> itemSharedService.findMapByCodes(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, ItemDTO> itemsByCodes(RequestContext context, Set<String> codes, boolean ignoreCase) {
        return batches(codes, ITEM_LIMIT, batch -> itemSharedService.findMapByCodes(
                context.getCompanyId(), context.getRequester(), batch, ignoreCase));
    }

    public Map<Long, ItemDTO> itemsWithExchangesByIds(RequestContext context, Set<Long> ids) {
        Map<Long, ItemDTO> items = itemsByIds(context, ids);
        loadExchanges(context, items.values());
        return items;
    }

    /** Cấu hình tạm cho query tồn/giá; JSON giữ nguyên BigDecimal và thứ tự revision của quy đổi. */
    public List<Map<String, Object>> itemConfigurations(Collection<ItemDTO> items) {
        List<Map<String, Object>> result = new ArrayList<>(items.size());
        for (ItemDTO item : items) {
            Map<String, Object> configuration = new LinkedHashMap<>();
            configuration.put("id", item.getId());
            configuration.put("code", item.getCode());
            configuration.put("name", item.getName());
            configuration.put("unit", item.getUnit());
            configuration.put("stock", item.getStock());
            configuration.put("pricing_method", item.getPricingMethod());
            configuration.put("standard_cost", item.getStandardCost());
            configuration.put("status", item.getStatus());
            configuration.put("last_cost", item.getLastCost());
            configuration.put("min_on_hand", item.getMinOnHand());
            configuration.put("max_on_hand", item.getMaxOnHand());
            configuration.put("goods_group_id", item.getGoodsGroupId());
            configuration.put("goods_type_id", item.getGoodsTypeId());
            configuration.put("serial_required", item.getSerialRequired());
            configuration.put("serial_supplier_required", item.getSerialSupplierRequired());
            configuration.put("use_manual_lot", item.getUseManualLot());
            configuration.put("expiry_managed", item.getExpiryManaged());
            configuration.put("expiry_calculation_method", item.getExpiryCalculationMethod());
            configuration.put("expiry_days", item.getExpiryDays());
            configuration.put("expiry_policy_version", item.getExpiryPolicyVersion());
            List<Map<String, Object>> exchanges = new ArrayList<>();
            if (item.getExchanges() != null) {
                for (ItemExchangeDTO exchange : item.getExchanges()) {
                    Map<String, Object> rule = new LinkedHashMap<>();
                    rule.put("id", exchange.getId());
                    rule.put("from_unit", exchange.getFromUnit());
                    rule.put("to_unit", exchange.getToUnit());
                    rule.put("rate", exchange.getRate());
                    rule.put("status", exchange.getStatus());
                    rule.put("modified_date", exchange.getModifiedDate() == null ? null : exchange.getModifiedDate().toString());
                    exchanges.add(rule);
                }
            }
            configuration.put("exchanges", exchanges);
            result.add(configuration);
        }
        return result;
    }

    /** Cấu hình migrate lấy theo tập ID nghiệp vụ; giá/đơn vị đã chụp trên chứng từ không bị ghi đè. */
    public List<Map<String, Object>> enrichMigrationItemConfigurations(
            RequestContext context, List<Map<String, Object>> rows) {
        Set<Long> itemIds = new HashSet<>();
        for (Map<String, Object> row : rows) {
            Long itemId = mapId(row, "item_id");
            if (itemId == null || itemId <= 0) {
                throw new BusinessException(ValidationCode.request_invalid);
            }
            itemIds.add(itemId);
        }
        Map<Long, ItemDTO> items = itemsByIds(context, itemIds);
        if (!items.keySet().containsAll(itemIds)) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            ItemDTO item = items.get(mapId(row, "item_id"));
            Map<String, Object> value = new LinkedHashMap<>(row);
            if (value.get("pricing_method") == null) {
                value.put("pricing_method", item.getPricingMethod());
            }
            value.put("standard_cost", item.getStandardCost());
            value.put("item_unit", item.getUnit());
            result.add(value);
        }
        return result;
    }

    public Map<String, ItemDTO> itemsWithExchangesByCodes(RequestContext context, Set<String> codes) {
        Map<String, ItemDTO> items = itemsByCodes(context, codes);
        loadExchanges(context, items.values());
        return items;
    }

    public Map<Long, ItemDTO> transactionItemsByIds(RequestContext context, Set<Long> ids) {
        return itemsWithExchangesByIds(context, ids);
    }

    public Map<String, ItemDTO> transactionItemsByCodes(RequestContext context, Set<String> codes) {
        return itemsWithExchangesByCodes(context, codes);
    }

    public Map<Long, ItemDTO> validationItemsByIds(RequestContext context, Set<Long> ids) {
        return itemsByIds(context, ids);
    }

    public Map<String, ItemDTO> validationItemsByCodes(RequestContext context, Set<String> codes) {
        return itemsByCodes(context, codes);
    }

    public void validateActiveItems(RequestContext context, Set<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        ValidateUtils.requireActiveInventoryItems(ids, validationItemsByIds(context, ids));
    }

    /**
     * Bổ sung quy đổi và tài khoản nhóm trên cùng batch Item dùng khi lưu/import.
     */
    public void loadExchanges(RequestContext context, Collection<ItemDTO> items) {
        Set<Long> groupIds = new HashSet<>();
        // Gom nhóm ngay lượt thu ID quy đổi có sẵn; không quét lại Item để lấy goodsGroupId.
        Set<Long> ids = items.stream().map(item -> {
            Long groupId = item.getGoodsGroupId();
            if (groupId != null && groupId > 0) {
                groupIds.add(groupId);
            }
            return item.getId();
        }).collect(Collectors.toSet());
        Map<Long, List<ItemExchangeDTO>> exchanges = batches(ids, ITEM_LIMIT,
                batch -> itemSharedService.findExchangeMapByItemIds(context.getCompanyId(), context.getRequester(),
                        batch));
        Map<Long, CategoryDetailsDTO> groups = categoriesByIds(context, groupIds);
        for (ItemDTO item : items) {
            item.setExchanges(exchanges.getOrDefault(item.getId(), List.of()));
            CategoryDetailsDTO group = groups.get(item.getGoodsGroupId());
            if (group == null) {
                continue;
            }
            // MD trả tài khoản trong info của nhóm; gán cùng cấp ItemDTO như luồng Kho cũ.
            // Tái dùng vòng gán quy đổi, không gọi API/query trong vòng xử lý từng Item.
            CategoryInfoDTO info = group.getInfo();
            item.setAccountId(info == null ? null : info.getAccountId());
            item.setRevenueAccount(info == null ? null : info.getRevenueAccount());
            item.setCogsAccount(info == null ? null : info.getCogsAccount());
        }
    }

    public Map<Long, SiteDTO> sitesByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, STORAGE_LIMIT,
                batch -> siteSharedService.findMapByIds(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<Long, String> siteRoles(RequestContext context, Set<Long> ids) {
        return batches(positiveIds(ids), STORAGE_LIMIT, batch -> siteSharedService.checkRoles(
                context.getCompanyId(), context.getRequester(),
                new StorageRequests.LookupRequest(batch, null, -1, false)));
    }

    /** Phạm vi đọc không phụ thuộc owner; READ_ONLY được query nghiệp vụ xử lý bằng createBy. */
    public Set<Long> readAllSiteIds(RequestContext context, Map<Long, SiteDTO> sites) {
        Map<Long, String> roles = siteRoles(context, sites.keySet());
        Set<Long> result = new HashSet<>();
        for (SiteDTO site : sites.values()) {
            String role = roles.get(site.getId());
            if (StorageRole.admin.name().equals(role) || StorageRole.member.name().equals(role)
                    && StoragePermission.READ_GROUP.name().equals(site.getPermission())) {
                result.add(site.getId());
            }
        }
        return result.isEmpty() ? Set.of(-2L) : result;
    }

    public Set<Long> readAllSiteIds(RequestContext context, Set<Long> siteIds) {
        return readAllSiteIds(context, sitesByIds(context, siteIds));
    }

    /** Giữ đúng điều kiện SQL cũ: membership không thay quyền READ_ONLY theo owner của dòng Kho. */
    public boolean canReadSite(RequestContext context, SiteDTO site, String role, String owner) {
        return site != null && (StorageRole.admin.name().equals(role)
                || StorageRole.member.name().equals(role) && (
                        StoragePermission.READ_GROUP.name().equals(site.getPermission())
                        || StoragePermission.READ_ONLY.name().equals(site.getPermission())
                                && (Objects.equals(context.getRequester(), owner) || "system".equals(owner))));
    }

    public Map<String, SiteDTO> sitesByCodes(RequestContext context, Set<String> codes) {
        return batches(codes, STORAGE_LIMIT,
                batch -> siteSharedService.findMapByCodes(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<Long, WarehouseDTO> warehousesByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, STORAGE_LIMIT,
                batch -> warehouseSharedService.findMapByIds(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, WarehouseDTO> warehousesByCodes(RequestContext context, Set<String> codes) {
        return batches(codes, STORAGE_LIMIT,
                batch -> warehouseSharedService.findMapByCodes(context.getCompanyId(), context.getRequester(), batch));
    }

    /** Dùng cho luồng cần toàn bộ Kho; MD kiểm soát trần kết quả và truyền lỗi khi vượt giới hạn. */
    public List<WarehouseDTO> allWarehouses(RequestContext context) {
        return warehouseSharedService.list(
                context.getCompanyId(), context.getRequester(), StorageRequests.SearchRequest.all());
    }

    public Map<Long, CategoryDetailsDTO> categoriesByTypeAndIds(
            RequestContext context, String type, Set<Long> ids) {
        return categoriesByIds(context, ids).values().stream()
                .filter(category -> type.equals(category.getType()))
                .collect(Collectors.toMap(CategoryDetailsDTO::getId, Function.identity()));
    }

    public Map<Long, WarehouseLocationDTO> locationsByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, STORAGE_LIMIT,
                batch -> warehouseLocationSharedService.findMapByIds(context.getCompanyId(), context.getRequester(), batch));
    }

    /** Nạp vị trí và toàn bộ tổ tiên theo batch; không đọc từng cha qua SDK. */
    public Map<Long, WarehouseLocationDTO> locationHierarchyByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, STORAGE_LIMIT, batch -> warehouseLocationSharedService.resolveHierarchy(
                context.getCompanyId(), context.getRequester(), new StorageRequests.LookupRequest(batch, null, -1, false))
                .stream().collect(Collectors.toMap(WarehouseLocationDTO::getId, location -> location, (first, ignored) -> first)));
    }

    public Map<String, WarehouseLocationDTO> physicalLocationsByCodes(RequestContext context, Set<String> codes) {
        return batches(codes, STORAGE_LIMIT,
                batch -> warehouseLocationSharedService.findMapByCodes(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, WarehouseLocationDTO> locationsByCodes(RequestContext context, Set<String> codes) {
        Map<String, WarehouseLocationDTO> locations = physicalLocationsByCodes(context, codes);
        if (codes == null || codes.isEmpty()) {
            return locations;
        }
        Set<String> rootCodes = new HashSet<>(codes);
        rootCodes.removeAll(locations.keySet());
        warehousesByCodes(context, rootCodes).forEach((code, warehouse) -> locations.put(code,
                WarehouseLocationDTO.builder().id(warehouse.getId()).code(code).name(warehouse.getName())
                        .warehouseId(warehouse.getId()).warehouseCode(code).warehouseName(warehouse.getName())
                        .siteId(warehouse.getSiteId()).siteCode(warehouse.getSiteCode()).siteName(warehouse.getSiteName())
                        .type(warehouse.getType()).pathCode(code).pathName(warehouse.getName()).level(0)
                        .description(warehouse.getDescription()).version(warehouse.getVersion())
                        .createDate(warehouse.getCreateDate()).createBy(warehouse.getCreateBy())
                        .modifiedDate(warehouse.getModifiedDate()).updateBy(warehouse.getUpdateBy())
                        .companyId(warehouse.getCompanyId()).status(warehouse.getStatus()).build()));
        return locations;
    }

    public Long locationIdByCode(RequestContext context, String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        WarehouseLocationDTO location = locationsByCodes(context, Set.of(code)).get(code);
        return location == null ? null : location.getId();
    }

    public Map<Long, CategoryDetailsDTO> categoriesByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, CATEGORY_LIMIT,
                batch -> categorySharedService.findMapByIds(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, CategoryDetailsDTO> categoriesByTypeAndCodes(
            RequestContext context, String type, Set<String> codes) {
        return batches(codes, CATEGORY_LIMIT,
                batch -> categorySharedService.findMapByCodes(context.getCompanyId(), context.getRequester(), type, batch));
    }

    public Map<Long, String> categoryCodesByIds(RequestContext context, Set<Long> ids) {
        return categoriesByIds(context, ids).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().getCode()));
    }

    /**
     * Nạp danh mục một lần theo tập ID của trang/lô, gồm cả chiều đích của movement.
     * Trong vòng map chỉ đọc RAM; giữ ID và số dư của Kho khi metadata không còn tồn tại.
     */
    public void enrichDimensions(RequestContext context, List<? extends InventoryDimensionDTO> rows) {
        if (rows.isEmpty()) {
            return;
        }
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        for (InventoryDimensionDTO row : rows) {
            itemIds.add(row.getItemId());
            siteIds.add(row.getSiteId());
            warehouseIds.add(row.getWarehouseId());
            locationIds.add(row.getLocationId());
            if (row instanceof InventoryMovementDTO movement) {
                siteIds.add(movement.getToSiteId());
                warehouseIds.add(movement.getToWarehouseId());
                locationIds.add(movement.getToLocationId());
            }
        }
        Map<Long, ItemDTO> items = itemsByIds(context, positiveIds(itemIds));
        Map<Long, SiteDTO> sites = sitesByIds(context, positiveIds(siteIds));
        Map<Long, WarehouseDTO> warehouses = warehousesByIds(context, positiveIds(warehouseIds));
        Map<Long, WarehouseLocationDTO> locations = locationsByIds(context, positiveIds(locationIds));
        for (InventoryDimensionDTO row : rows) {
            ItemDTO item = catalogValue(items, row.getItemId());
            SiteDTO site = catalogValue(sites, row.getSiteId());
            WarehouseDTO warehouse = catalogValue(warehouses, row.getWarehouseId());
            WarehouseLocationDTO location = catalogValue(locations, row.getLocationId());
            row.setItemCode(item == null ? null : item.getCode());
            row.setItemName(item == null ? null : item.getName());
            row.setSiteCode(site == null ? null : site.getCode());
            row.setSiteName(site == null ? null : site.getName());
            row.setWarehouseCode(warehouse == null ? null : warehouse.getCode());
            row.setWarehouseName(warehouse == null ? null : warehouse.getName());
            row.setLocationCode(location == null ? null : location.getCode());
            row.setLocationName(location == null ? null : location.getName());
            if (row instanceof InventoryMovementDTO movement) {
                SiteDTO targetSite = catalogValue(sites, movement.getToSiteId());
                WarehouseDTO targetWarehouse = catalogValue(warehouses, movement.getToWarehouseId());
                WarehouseLocationDTO targetLocation = catalogValue(locations, movement.getToLocationId());
                movement.setToSiteCode(targetSite == null ? null : targetSite.getCode());
                movement.setToSiteName(targetSite == null ? null : targetSite.getName());
                movement.setToWarehouseCode(targetWarehouse == null ? null : targetWarehouse.getCode());
                movement.setToWarehouseName(targetWarehouse == null ? null : targetWarehouse.getName());
                movement.setToLocationCode(targetLocation == null ? null : targetLocation.getCode());
                movement.setToLocationName(targetLocation == null ? null : targetLocation.getName());
            }
        }
    }

    private Set<Long> positiveIds(Set<Long> ids) {
        return ids.stream().filter(Objects::nonNull).filter(id -> id > 0).collect(Collectors.toSet());
    }

    /**
     * Các DTO giao dịch/tồn cũ chưa có chung base class: map trên DTO mutable đang có,
     * không tạo DTO cho từng query và không đẩy lookup xuống vòng lặp hoặc repository.
     */
    public Map<Long, ItemDTO> enrichCatalogRows(RequestContext context, Collection<?> rows) {
        return enrichCatalogRows(context, rows, null);
    }

    public Map<Long, ItemDTO> enrichCatalogRows(RequestContext context, Collection<?> rows,
            Map<Long, ItemDTO> resolvedItems) {
        return enrichCatalogRows(context, rows, resolvedItems, null);
    }

    @Getter
    @RequiredArgsConstructor
    public static final class CatalogReferences {
        private final Map<Long, ItemDTO> items;
        private final Map<Long, SiteDTO> sites;
        private final Map<Long, WarehouseDTO> warehouses;
        private final Map<Long, WarehouseLocationDTO> locations;
        private final boolean complete;

        public CatalogReferences(Map<Long, ItemDTO> items, Map<Long, SiteDTO> sites,
                Map<Long, WarehouseDTO> warehouses, Map<Long, WarehouseLocationDTO> locations) {
            this(items, sites, warehouses, locations, false);
        }
    }

    /** Phạm vi ID lấy từ bảng nghiệp vụ, nạp một lần trước lọc/paging và tái dùng khi map trang. */
    public CatalogReferences references(RequestContext context, Collection<Object[]> dimensions) {
        return references(context, dimensions, false);
    }

    public CatalogReferences references(RequestContext context, Collection<Object[]> dimensions, boolean includeLocationAncestors) {
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        for (Object[] dimension : dimensions) {
            if (dimension[0] != null) itemIds.add(((Number) dimension[0]).longValue());
            if (dimension[1] != null) siteIds.add(((Number) dimension[1]).longValue());
            if (dimension[2] != null) warehouseIds.add(((Number) dimension[2]).longValue());
            if (dimension[3] != null) locationIds.add(((Number) dimension[3]).longValue());
        }
        return new CatalogReferences(itemsByIds(context, positiveIds(itemIds)), sitesByIds(context, positiveIds(siteIds)),
                warehousesByIds(context, positiveIds(warehouseIds)),
                includeLocationAncestors ? locationHierarchyByIds(context, positiveIds(locationIds))
                        : locationsByIds(context, positiveIds(locationIds)), true);
    }

    /** Bổ sung nhãn chẩn đoán cho native query; không sửa số dư/ID hoặc map do repository trả về. */
    public List<Map<String, Object>> enrichCatalogMaps(RequestContext context, List<Map<String, Object>> rows) {
        return enrichCatalogMaps(context, rows, null);
    }

    public List<Map<String, Object>> enrichCatalogMaps(
            RequestContext context, List<Map<String, Object>> rows, Map<Long, ItemDTO> resolvedItems) {
        if (rows.isEmpty()) {
            return rows;
        }
        List<Object[]> dimensions = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            dimensions.add(new Object[]{resolvedItems == null ? row.get("item_id") : null,
                    row.get("site_id"), row.get("warehouse_id"), row.get("location_id")});
        }
        CatalogReferences references = references(context, dimensions);
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, Object> value = new LinkedHashMap<>(row);
            ItemDTO item = catalogValue(resolvedItems == null ? references.getItems() : resolvedItems, mapId(row, "item_id"));
            SiteDTO site = catalogValue(references.getSites(), mapId(row, "site_id"));
            WarehouseDTO warehouse = catalogValue(references.getWarehouses(), mapId(row, "warehouse_id"));
            WarehouseLocationDTO location = catalogValue(references.getLocations(), mapId(row, "location_id"));
            value.put("item_code", item == null ? null : item.getCode());
            value.put("item_name", item == null ? null : item.getName());
            value.put("site_code", site == null ? null : site.getCode());
            value.put("site_name", site == null ? null : site.getName());
            value.put("warehouse_code", warehouse == null ? null : warehouse.getCode());
            value.put("warehouse_name", warehouse == null ? null : warehouse.getName());
            value.put("location_code", location == null ? null : location.getCode());
            value.put("location_name", location == null ? null : location.getName());
            result.add(value);
        }
        return result;
    }

    private static Long mapId(Map<String, Object> row, String key) {
        return row.get(key) == null ? null : ((Number) row.get(key)).longValue();
    }

    public Map<Long, ItemDTO> enrichWithReferences(
            RequestContext context, Collection<?> rows, CatalogReferences references) {
        return enrichCatalogRows(context, rows, references.getItems(), references);
    }

    private Map<Long, ItemDTO> enrichCatalogRows(RequestContext context, Collection<?> rows,
            Map<Long, ItemDTO> resolvedItems, CatalogReferences references) {
        if (rows.isEmpty()) {
            return Map.of();
        }
        List<BeanWrapper> beans = new ArrayList<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        for (Object row : rows) {
            beans.add(new BeanWrapperImpl(row));
        }
        // Một lượt gom toàn bộ ID nguồn/đích và lô con, không scan từng danh mục riêng.
        for (int index = 0; index < beans.size(); index++) {
            BeanWrapper bean = beans.get(index);
            if (bean.isWritableProperty("itemCode") || bean.isWritableProperty("itemName")
                    || bean.isWritableProperty("pricingMethod") || bean.isWritableProperty("baseUnit")) {
                addCatalogIds(itemIds, bean, "itemId", "toItemId");
            }
            if (bean.isWritableProperty("siteCode") || bean.isWritableProperty("siteName")
                    || bean.isWritableProperty("toSiteCode") || bean.isWritableProperty("toSiteName")) {
                addCatalogIds(siteIds, bean, "siteId", "toSiteId");
            }
            if (bean.isWritableProperty("warehouseCode") || bean.isWritableProperty("warehouseName")
                    || bean.isWritableProperty("toWarehouseCode") || bean.isWritableProperty("toWarehouseName")) {
                addCatalogIds(warehouseIds, bean, "warehouseId", "toWarehouseId");
            }
            if (bean.isWritableProperty("locationCode") || bean.isWritableProperty("locationName")
                    || bean.isWritableProperty("toLocationCode") || bean.isWritableProperty("toLocationName")) {
                addCatalogIds(locationIds, bean, "locationId", "toLocationId");
                addCatalogIds(locationIds, bean, "catalogLocationId", "catalogLocationId");
            }
            if (bean.isReadableProperty("lotTransactionTransferDTO")) {
                Object target = bean.getPropertyValue("lotTransactionTransferDTO");
                if (target != null) {
                    beans.add(new BeanWrapperImpl(target));
                }
            }
            if (bean.isReadableProperty("lotTransactions")) {
                Object nested = bean.getPropertyValue("lotTransactions");
                if (nested instanceof Collection<?> lots) {
                    lots.forEach(lot -> beans.add(new BeanWrapperImpl(lot)));
                }
            }
        }
        Map<Long, ItemDTO> items = references != null
                ? references.isComplete() ? references.getItems()
                        : completeCatalog(itemIds, references.getItems(), ids -> itemsByIds(context, ids))
                : resolvedItems == null ? itemsByIds(context, itemIds) : resolvedItems;
        Map<Long, SiteDTO> sites = references == null ? sitesByIds(context, siteIds)
                : references.isComplete() ? references.getSites()
                        : completeCatalog(siteIds, references.getSites(), ids -> sitesByIds(context, ids));
        Map<Long, WarehouseDTO> warehouses = references == null ? warehousesByIds(context, warehouseIds)
                : references.isComplete() ? references.getWarehouses()
                        : completeCatalog(warehouseIds, references.getWarehouses(), ids -> warehousesByIds(context, ids));
        Map<Long, WarehouseLocationDTO> locations = references == null ? locationsByIds(context, locationIds)
                : references.isComplete() ? references.getLocations()
                        : completeCatalog(locationIds, references.getLocations(), ids -> locationsByIds(context, ids));
        for (BeanWrapper bean : beans) {
            ItemDTO item = catalogValue(items, catalogId(bean, "itemId"));
            SiteDTO site = catalogValue(sites, catalogId(bean, "siteId"));
            WarehouseDTO warehouse = catalogValue(warehouses, catalogId(bean, "warehouseId"));
            WarehouseLocationDTO location = catalogValue(locations, catalogId(bean, "locationId"));
            if (location == null) {
                location = catalogValue(locations, catalogId(bean, "catalogLocationId"));
            }
            putCatalog(bean, "itemCode", item == null ? null : item.getCode(), false);
            putCatalog(bean, "itemName", item == null ? null : item.getName(), false);
            putCatalog(bean, "itemSku", item == null ? null : item.getSku(), false);
            putCatalog(bean, "itemDescription", item == null ? null : item.getDescription(), false);
            putCatalog(bean, "itemUnit", item == null ? null : item.getUnit(), false);
            putCatalog(bean, "shelfLife", item == null ? null : item.getShelfLife(), false);
            putCatalog(bean, "catalogItemStatus", item == null ? null : item.getStatus(), false);
            putCatalog(bean, "itemAccountId", item == null ? null : item.getAccountId(), false);
            putCatalog(bean, "itemPricingMethod", item == null ? null : item.getPricingMethod(), true);
            putCatalog(bean, "lotManaged", item != null && Boolean.TRUE.equals(item.getLotManaged()), false);
            putCatalog(bean, "itemSerialRequired", item != null && Boolean.TRUE.equals(item.getSerialRequired()), false);
            putCatalog(bean, "itemSerialSupplierRequired", item != null && Boolean.TRUE.equals(item.getSerialSupplierRequired()), false);
            putCatalog(bean, "goodsGroupId", item == null ? null : item.getGoodsGroupId(), false);
            putCatalog(bean, "goodsTypeId", item == null ? null : item.getGoodsTypeId(), false);
            putCatalog(bean, "minOnHand", item == null ? null : item.getMinOnHand(), false);
            putCatalog(bean, "maxOnHand", item == null ? null : item.getMaxOnHand(), false);
            // Snapshot trên chứng từ/history luôn thắng cấu hình hiện tại của danh mục.
            putCatalog(bean, "pricingMethod", item == null ? null : item.getPricingMethod(), true);
            putCatalog(bean, "unitBase", item == null ? null : item.getUnit(), true);
            putCatalog(bean, "baseUnit", item == null ? null : item.getUnit(), true);
            putCatalog(bean, "standardCost", item == null ? null : item.getStandardCost(), true);
            putCatalog(bean, "siteCode", site == null ? null : site.getCode(), false);
            putCatalog(bean, "siteName", site == null ? null : site.getName(), false);
            putCatalog(bean, "warehouseCode", warehouse == null ? null : warehouse.getCode(), false);
            putCatalog(bean, "warehouseName", warehouse == null ? null : warehouse.getName(), false);
            putCatalog(bean, "warehouseType", warehouse == null ? null : warehouse.getType(), false);
            putCatalog(bean, "locationCode", location == null ? null : location.getCode(), false);
            putCatalog(bean, "locationName", location == null ? null : location.getName(), false);
            putCatalog(bean, "locationType", location == null ? null : location.getType(), true);
            putCatalog(bean, "locationPathCode", location == null ? null : location.getPathCode(), false);
            putCatalog(bean, "locationPathName", location == null ? null : location.getPathName(), false);
            putCatalog(bean, "locationPolicy", location == null ? null : location.getPolicy(), false);
            SiteDTO targetSite = catalogValue(sites, catalogId(bean, "toSiteId"));
            WarehouseDTO targetWarehouse = catalogValue(warehouses, catalogId(bean, "toWarehouseId"));
            WarehouseLocationDTO targetLocation = catalogValue(locations, catalogId(bean, "toLocationId"));
            putCatalog(bean, "toSiteCode", targetSite == null ? null : targetSite.getCode(), false);
            putCatalog(bean, "toSiteName", targetSite == null ? null : targetSite.getName(), false);
            putCatalog(bean, "toWarehouseCode", targetWarehouse == null ? null : targetWarehouse.getCode(), false);
            putCatalog(bean, "toWarehouseName", targetWarehouse == null ? null : targetWarehouse.getName(), false);
            putCatalog(bean, "toLocationCode", targetLocation == null ? null : targetLocation.getCode(), false);
            putCatalog(bean, "toLocationName", targetLocation == null ? null : targetLocation.getName(), false);
        }
        return items;
    }

    /** Đóng cursor Kho trước khi gọi MD; caller tiếp tục xử lý DTO đã được bổ sung theo lô. */
    public <T> List<T> readCatalogRows(RequestContext context, Stream<T> stream) {
        List<T> rows;
        try (stream) {
            rows = stream.toList();
        }
        enrichCatalogRows(context, rows);
        return rows;
    }

    /** Lọc eligibility bằng Item MD trước khi caller ghi sổ hoặc sinh tác vụ; null giữ mọi dòng. */
    public List<InvTransactionDTO> readStockTransactions(RequestContext context,
            Stream<InvTransactionDTO> stream, Boolean stock) {
        List<InvTransactionDTO> rows;
        try (stream) {
            rows = stream.toList();
        }
        Map<Long, ItemDTO> items = enrichCatalogRows(context, rows);
        if (stock == null) {
            return rows;
        }
        return rows.stream().filter(row -> {
            ItemDTO item = catalogValue(items, row.getItemId());
            return item != null && Integer.valueOf(1).equals(item.getStatus()) && stock.equals(item.getStock());
        }).toList();
    }

    public Set<Long> itemIdsForExactCode(RequestContext context, String code) {
        if (unfilteredText(code)) {
            return Set.of(-1L);
        }
        Set<Long> ids = itemsByCodes(context, Set.of(code)).values().stream()
                .map(ItemDTO::getId).collect(Collectors.toSet());
        return ids.isEmpty() ? Set.of(-2L) : ids;
    }

    public Set<Long> itemIdsByCodes(RequestContext context, Set<String> codes) {
        return noMatchIfEmpty(itemsByCodes(context, codes).values().stream()
                .map(ItemDTO::getId).collect(Collectors.toSet()));
    }

    public Set<Long> siteIdsByCodes(RequestContext context, Set<String> codes) {
        return noMatchIfEmpty(sitesByCodes(context, codes).values().stream()
                .map(SiteDTO::getId).collect(Collectors.toSet()));
    }

    public Set<Long> warehouseIdsByCodes(RequestContext context, Set<String> codes) {
        return noMatchIfEmpty(warehousesByCodes(context, codes).values().stream()
                .map(WarehouseDTO::getId).collect(Collectors.toSet()));
    }

    public Set<Long> locationIdsByCodes(RequestContext context, Set<String> codes) {
        return noMatchIfEmpty(physicalLocationsByCodes(context, codes).values().stream()
                .map(WarehouseLocationDTO::getId).collect(Collectors.toSet()));
    }

    private Set<Long> noMatchIfEmpty(Set<Long> ids) {
        return ids.isEmpty() ? Set.of(-2L) : ids;
    }

    private void addCatalogIds(Set<Long> ids, BeanWrapper bean, String source, String target) {
        Long sourceId = catalogId(bean, source);
        Long targetId = catalogId(bean, target);
        if (sourceId != null && sourceId > 0) ids.add(sourceId);
        if (targetId != null && targetId > 0) ids.add(targetId);
    }

    private <T> Map<Long, T> completeCatalog(Set<Long> ids, Map<Long, T> known,
            Function<Set<Long>, Map<Long, T>> lookup) {
        Set<Long> missing = new HashSet<>(ids);
        missing.removeAll(known.keySet());
        if (missing.isEmpty()) return known;
        Map<Long, T> result = new HashMap<>(known);
        result.putAll(lookup.apply(missing));
        return result;
    }

    private <T> T catalogValue(Map<Long, T> values, Long id) {
        return id == null ? null : values.get(id);
    }

    private Long catalogId(BeanWrapper bean, String name) {
        Object value = bean.isReadableProperty(name) ? bean.getPropertyValue(name) : null;
        return value == null ? null : ((Number) value).longValue();
    }

    private void putCatalog(BeanWrapper bean, String property, Object value, boolean onlyMissing) {
        if (bean.isWritableProperty(property)
                && (!onlyMissing || bean.getPropertyValue(property) == null)) {
            bean.setPropertyValue(property, value);
        }
    }

    /** Tập ứng viên Item trước query Kho; giữ LIKE có %, _ và escape của endpoint cũ. */
    public Set<Long> itemIdsForSqlLike(RequestContext context, String keyword, String code) {
        if (unfilteredText(keyword) && unfilteredText(code)) {
            return Set.of(-1L);
        }
        String providerKeyword = !unfilteredText(keyword) ? keyword : code;
        if (providerKeyword.indexOf('%') >= 0 || providerKeyword.indexOf('_') >= 0
                || providerKeyword.indexOf('\\') >= 0) {
            providerKeyword = null;
        }
        Set<Long> result = new HashSet<>();
        for (int page = 0; ; page++) {
            ItemRecords.PageRecord response = itemSharedService.searchV2(context.getCompanyId(), context.getRequester(),
                    new ItemRequests.SearchRequest(providerKeyword, -1, null, null, null, page, 200));
            for (ItemDTO item : response.content()) {
                if ((unfilteredText(keyword) || sqlContains(item.getCode(), keyword) || sqlContains(item.getName(), keyword))
                        && (unfilteredText(code) || sqlContains(item.getCode(), code))) {
                    result.add(item.getId());
                }
            }
            if ((long) (page + 1) * 200 >= response.total()) {
                return result;
            }
            if (response.content().isEmpty()) {
                throw new BusinessException(ValidationCode.request_invalid);
            }
        }
    }

    public boolean unfilteredText(String text) {
        return text == null || "#".equals(text);
    }

    public boolean sqlContains(String value, String pattern) {
        return sqlContains(value, pattern, true);
    }

    public boolean sqlContainsCaseSensitive(String value, String pattern) {
        return sqlContains(value, pattern, false);
    }

    private boolean sqlContains(String value, String pattern, boolean ignoreCase) {
        if (value == null) {
            return false;
        }
        String sqlPattern = "%" + pattern + "%";
        StringBuilder regex = new StringBuilder(ignoreCase ? "(?isu)" : "(?su)");
        for (int index = 0; index < sqlPattern.length(); index++) {
            char character = sqlPattern.charAt(index);
            if (character == '\\' && index + 1 < sqlPattern.length()) {
                regex.append(Pattern.quote(String.valueOf(sqlPattern.charAt(++index))));
            } else if (character == '%') {
                regex.append(".*");
            } else if (character == '_') {
                regex.append('.');
            } else {
                regex.append(Pattern.quote(String.valueOf(character)));
            }
        }
        return value.matches(regex.toString());
    }

    private static <K, V> Map<K, V> batches(
            Set<K> selectors, int limit, Function<Set<K>, Map<K, V>> lookup) {
        Map<K, V> result = new HashMap<>();
        if (selectors == null || selectors.isEmpty()) {
            return result;
        }
        if (selectors.size() <= limit) {
            result.putAll(lookup.apply(selectors));
            return result;
        }
        List<K> keys = new ArrayList<>(selectors);
        for (int start = 0; start < keys.size(); start += limit) {
            result.putAll(lookup.apply(new HashSet<>(keys.subList(start, Math.min(start + limit, keys.size())))));
        }
        return result;
    }

    public Map<String, LocationResolved> locationNames(CatalogReferences references) {
        Map<Long, WarehouseLocationDTO> locationMap = references.getLocations();
        Map<Long, String> warehouseNameMap = references.getWarehouses().values().stream()
                .filter(warehouse -> warehouse.getName() != null)
                .collect(Collectors.toMap(WarehouseDTO::getId, WarehouseDTO::getName, (first, ignored) -> first));

        Map<String, LocationResolved> result = new HashMap<>();
        for (WarehouseLocationDTO wl : locationMap.values()) {
            LocationResolved resolved = new LocationResolved();
            resolved.setLocationCode(wl.getCode());
            resolved.setWarehouse(warehouseNameMap.get(wl.getWarehouseId()));

            WarehouseLocationDTO current = wl;
            Set<Long> visited = new HashSet<>();
            while (current != null && visited.add(current.getId()) &&
                    Objects.equals(current.getWarehouseId(), wl.getWarehouseId())) {
                if (current.getType() != null) {
                    switch (current.getType().toLowerCase()) {
                        case "zone":
                            resolved.setZone(current.getName());
                            break;
                        case "rack":
                            resolved.setRack(current.getName());
                            break;
                        case "row":
                        case "cell":
                        case "bin":
                            resolved.setCell(current.getName());
                            break;
                    }
                }
                current = current.getParentId() == null ? null : locationMap.get(current.getParentId());
            }
            result.put(wl.getCode(), resolved);
        }
        return result;
    }
}
