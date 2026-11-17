package com.xdp.inv.wms.service;

import java.beans.Introspector;
import java.lang.reflect.Method;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.inv.wms.request.dto.projection.WmsRequestLineRefProjection;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.data.projection.ProjectionFactory;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.LotService;
import com.xdp.inv.wms.request.dto.WmsMasterDataLineDTO;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RegisterReflectionForBinding({WmsRequestLineRefDTO.class, WmsRequestLineRefProjection.class})
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class WmsEnrichmentService {

    private static final Set<String> REFERENCE_METADATA = Set.of("itemCode", "itemName", "siteCode", "warehouseCode",
            "locationCode", "locationName", "toSiteCode", "toWarehouseCode", "toLocationCode", "toLocationName");
    private final ProjectionFactory referenceProjectionFactory = new SpelAwareProxyProjectionFactory();


    private final LotService lotService;

    private final MdInventoryCatalog mdCatalog;

    private final LotMasterRepo lotMasterRepo;
    private final CategorySharedService categorySharedService;

    // ============================================================================
    // BATCH ENRICHMENT METHODS FOR LEGACY TRANSACTION DATA
    // ============================================================================

    public void enrichTransactionDTOs(RequestContext context, List<InvTransactionDTO> transactions) {
        if (CollectionUtils.isEmpty(transactions)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (InvTransactionDTO dto : transactions) {
            if (StringUtils.isNotEmpty(dto.getItemCode())) {
                itemCodes.add(dto.getItemCode());
            }
            if (StringUtils.isNotEmpty(dto.getSiteCode())) {
                siteCodes.add(dto.getSiteCode());
            }
            if (StringUtils.isNotEmpty(dto.getWarehouseCode())) {
                warehouseCodes.add(dto.getWarehouseCode());
            }
            if (StringUtils.isNotEmpty(dto.getLocationCode())) {
                locationCodes.add(dto.getLocationCode());
            }
            if (StringUtils.isNotEmpty(dto.getLotCode())) {
                lotCodes.add(dto.getLotCode());
            }
        }

        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : mdCatalog.itemsByCodes(context, itemCodes);
        Map<String, SiteDTO> siteMap = siteCodes.isEmpty() ? Map.of() : mdCatalog.sitesByCodes(context, siteCodes);
        Map<String, WarehouseDTO> warehouseMap = warehouseCodes.isEmpty()
                ? Map.of()
                : mdCatalog.warehousesByCodes(context, warehouseCodes);
        Map<String, WarehouseLocationDTO> locationMap = locationCodes.isEmpty() ? Map.of() :
                mdCatalog.locationsByCodes(context, locationCodes);
        Map<String, LotMasterDTO> lotMap = lotCodes.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotCodes);

        for (InvTransactionDTO dto : transactions) {
            if (StringUtils.isNotEmpty(dto.getItemCode())) {
                Optional.ofNullable(itemMap.get(dto.getItemCode()))
                        .map(ItemDTO::getCode)
                        .ifPresent(dto::setItemCode);
            }
            if (StringUtils.isNotEmpty(dto.getSiteCode())) {
                Optional.ofNullable(siteMap.get(dto.getSiteCode()))
                        .map(SiteDTO::getCode)
                        .ifPresent(dto::setSiteCode);
            }
            if (StringUtils.isNotEmpty(dto.getWarehouseCode())) {
                Optional.ofNullable(warehouseMap.get(dto.getWarehouseCode()))
                        .map(WarehouseDTO::getCode)
                        .ifPresent(dto::setWarehouseCode);
            }
            if (StringUtils.isNotEmpty(dto.getLocationCode())) {
                Optional.ofNullable(locationMap.get(dto.getLocationCode()))
                        .map(WarehouseLocationDTO::getCode)
                        .ifPresent(dto::setLocationCode);
            }
            if (StringUtils.isNotEmpty(dto.getLotCode())) {
                Optional.ofNullable(lotMap.get(dto.getLotCode()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(dto::setLotCode);
            }
        }
    }

    public void enrichLotTransactionDTOs(RequestContext context, List<LotTransactionDTO> lotTransactions) {
        if (CollectionUtils.isEmpty(lotTransactions)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (LotTransactionDTO dto : lotTransactions) {
            if (StringUtils.isNotEmpty(dto.getItemCode())) {
                itemCodes.add(dto.getItemCode());
            }
            if (StringUtils.isNotEmpty(dto.getSiteCode())) {
                siteCodes.add(dto.getSiteCode());
            }
            if (StringUtils.isNotEmpty(dto.getWarehouseCode())) {
                warehouseCodes.add(dto.getWarehouseCode());
            }
            if (StringUtils.isNotEmpty(dto.getLocationCode())) {
                locationCodes.add(dto.getLocationCode());
            }
            if (StringUtils.isNotEmpty(dto.getLotCode())) {
                lotCodes.add(dto.getLotCode());
            }
        }

        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : mdCatalog.itemsByCodes(context, itemCodes);
        Map<String, SiteDTO> siteMap = siteCodes.isEmpty() ? Map.of() : mdCatalog.sitesByCodes(context, siteCodes);
        Map<String, WarehouseDTO> warehouseMap = warehouseCodes.isEmpty()
                ? Map.of()
                : mdCatalog.warehousesByCodes(context, warehouseCodes);
        Map<String, WarehouseLocationDTO> locationMap = locationCodes.isEmpty() ? Map.of() :
                mdCatalog.locationsByCodes(context, locationCodes);
        Map<String, LotMasterDTO> lotMap = lotCodes.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotCodes);

        for (LotTransactionDTO dto : lotTransactions) {
            if (StringUtils.isNotEmpty(dto.getItemCode())) {
                Optional.ofNullable(itemMap.get(dto.getItemCode()))
                        .map(ItemDTO::getCode)
                        .ifPresent(dto::setItemCode);
            }
            if (StringUtils.isNotEmpty(dto.getSiteCode())) {
                Optional.ofNullable(siteMap.get(dto.getSiteCode()))
                        .map(SiteDTO::getCode)
                        .ifPresent(dto::setSiteCode);
            }
            if (StringUtils.isNotEmpty(dto.getWarehouseCode())) {
                Optional.ofNullable(warehouseMap.get(dto.getWarehouseCode()))
                        .map(WarehouseDTO::getCode)
                        .ifPresent(dto::setWarehouseCode);
            }
            if (StringUtils.isNotEmpty(dto.getLocationCode())) {
                Optional.ofNullable(locationMap.get(dto.getLocationCode()))
                        .map(WarehouseLocationDTO::getCode)
                        .ifPresent(dto::setLocationCode);
            }
            if (StringUtils.isNotEmpty(dto.getLotCode())) {
                Optional.ofNullable(lotMap.get(dto.getLotCode()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(dto::setLotCode);
            }
        }
    }

    public void enrichRequestHeader(RequestContext context, WmsRequestHeader header, WmsRequestHeaderDTO dto) {
        if (header == null || dto == null) return;

        if (header.getCateRequestId() == null && dto.getCateRequestCode() != null) {
            // Mã legacy không có type phải tra trực tiếp MD; không dùng ID từ bảng Category cũ của Kho.
            List<CategoryDetailsDTO> cats = categorySharedService.findByCodes(
                    context.getCompanyId(), context.getRequester(), Set.of(dto.getCateRequestCode()));
            if (cats.size() > 1) {
                // Trùng mã giữa các type: caller phải truyền ID, không tự chọn một danh mục bất kỳ.
                throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
            }
            if (!cats.isEmpty()) {
                CategoryDetailsDTO candidate = cats.getFirst();
                if (Objects.equals(candidate.getCode(), dto.getCateRequestCode())) {
                    header.setCateRequestId(candidate.getId());
                    dto.setCateRequestId(candidate.getId());
                }
            }
        }

        if (header.getCateRequestId() != null) {
            dto.setCateRequestId(header.getCateRequestId());
            if (dto.getCateRequestCode() == null) {
                dto.setCateRequestCode(mdCatalog.categoryCodesByIds(context, Set.of(header.getCateRequestId()))
                        .get(header.getCateRequestId()));
            }
        }
    }

    public void enrichRequestLinesFromDTOs(RequestContext context, List<WmsRequestLine> targets, List<InvTransactionDTO> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvTransactionDTO source = sources.get(i);
            if (StringUtils.isNotEmpty(source.getItemCode())) itemCodes.add(source.getItemCode());
            if (StringUtils.isNotEmpty(source.getWarehouseCode())) warehouseCodes.add(source.getWarehouseCode());
            if (StringUtils.isNotEmpty(source.getLocationCode())) locationCodes.add(source.getLocationCode());
            if (StringUtils.isNotEmpty(source.getLotCode())) lotCodes.add(source.getLotCode());
        }

        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : mdCatalog.itemsByCodes(context, itemCodes);
        Map<String, WarehouseDTO> warehouseMap = warehouseCodes.isEmpty()
                ? Map.of()
                : mdCatalog.warehousesByCodes(context, warehouseCodes);
        Map<String, WarehouseLocationDTO> locationMap = locationCodes.isEmpty() ? Map.of() :
                mdCatalog.locationsByCodes(context, locationCodes);
        Map<String, LotMasterDTO> lotMap = lotCodes.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotCodes);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            WmsRequestLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (source.getItemCode() != null) {
                Optional.ofNullable(itemMap.get(source.getItemCode())).ifPresent(item -> target.setItemId(item.getId()));
            }
            if (source.getWarehouseCode() != null) {
                Optional.ofNullable(warehouseMap.get(source.getWarehouseCode())).ifPresent(wh -> target.setWarehouseId(wh.getId()));
            }
            if (source.getLocationCode() != null) {
                Optional.ofNullable(locationMap.get(source.getLocationCode())).ifPresent(loc -> target.setLocationId(loc.getId()));
            }
            if (source.getLotCode() != null) {
                Optional.ofNullable(lotMap.get(source.getLotCode())).ifPresent(lot -> target.setLotId(lot.getId()));
            }
        }
    }

    public void enrichRequestLinesFromLineDTOs(RequestContext context, List<WmsRequestLine> targets, List<WmsRequestLineDTO> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            WmsRequestLineDTO source = sources.get(i);
            if (StringUtils.isNotEmpty(source.getItemCode())) itemCodes.add(source.getItemCode());
            if (StringUtils.isNotEmpty(source.getSiteCode())) siteCodes.add(source.getSiteCode());
            if (StringUtils.isNotEmpty(source.getToSiteCode())) siteCodes.add(source.getToSiteCode());
            if (StringUtils.isNotEmpty(source.getWarehouseCode())) warehouseCodes.add(source.getWarehouseCode());
            if (StringUtils.isNotEmpty(source.getLocationCode())) locationCodes.add(source.getLocationCode());
            if (StringUtils.isNotEmpty(source.getToWarehouseCode())) warehouseCodes.add(source.getToWarehouseCode());
            if (StringUtils.isNotEmpty(source.getToLocationCode())) locationCodes.add(source.getToLocationCode());
            if (StringUtils.isNotEmpty(source.getLotCode())) lotCodes.add(source.getLotCode());
        }

        // Resolve against the same local master data used by request validation.
        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : mdCatalog.itemsByCodes(context, itemCodes);
        Map<String, SiteDTO> siteMap = siteCodes.isEmpty() ? Map.of() : mdCatalog.sitesByCodes(context, siteCodes);
        Map<String, WarehouseDTO> warehouseMap = warehouseCodes.isEmpty()
                ? Map.of()
                : mdCatalog.warehousesByCodes(context, warehouseCodes);
        Map<String, WarehouseLocationDTO> locationMap = locationCodes.isEmpty() ? Map.of() :
                mdCatalog.locationsByCodes(context, locationCodes);
        Map<String, LotMasterDTO> lotMap = lotCodes.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotCodes);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            WmsRequestLine target = targets.get(i);
            WmsRequestLineDTO source = sources.get(i);

            if (StringUtils.isNotBlank(source.getItemType())) {
                target.setItemType(source.getItemType());
            }

            if (source.getItemCode() != null) {
                Optional.ofNullable(itemMap.get(source.getItemCode())).ifPresent(item -> {
                    target.setItemId(item.getId());
                    if (StringUtils.isBlank(target.getItemType()) && StringUtils.isNotBlank(item.getItemType())) {
                        target.setItemType(item.getItemType());
                    }
                });
            }
            if (target.getItemId() == null && source.getItemId() != null) {
                target.setItemId(source.getItemId());
            }

            if (source.getSiteCode() != null) {
                Optional.ofNullable(siteMap.get(source.getSiteCode())).ifPresent(site -> target.setSiteId(site.getId()));
            }
            if (target.getSiteId() == null && source.getSiteId() != null) {
                target.setSiteId(source.getSiteId());
            }

            if (source.getToSiteCode() != null) {
                Optional.ofNullable(siteMap.get(source.getToSiteCode())).ifPresent(toSite -> target.setToSiteId(toSite.getId()));
            }
            if (target.getToSiteId() == null && source.getToSiteId() != null) {
                target.setToSiteId(source.getToSiteId());
            }

            if (source.getWarehouseCode() != null) {
                Optional.ofNullable(warehouseMap.get(source.getWarehouseCode())).ifPresent(wh -> target.setWarehouseId(wh.getId()));
            }
            if (target.getWarehouseId() == null && source.getWarehouseId() != null) {
                target.setWarehouseId(source.getWarehouseId());
            }

            if (source.getLocationCode() != null) {
                Optional.ofNullable(locationMap.get(source.getLocationCode())).ifPresent(loc -> target.setLocationId(loc.getId()));
            }
            if (target.getLocationId() == null && source.getLocationId() != null) {
                target.setLocationId(source.getLocationId());
            }

            if (source.getToWarehouseCode() != null) {
                Optional.ofNullable(warehouseMap.get(source.getToWarehouseCode())).ifPresent(toWh -> target.setToWarehouseId(toWh.getId()));
            }
            if (target.getToWarehouseId() == null && source.getToWarehouseId() != null) {
                target.setToWarehouseId(source.getToWarehouseId());
            }

            if (source.getToLocationCode() != null) {
                Optional.ofNullable(locationMap.get(source.getToLocationCode())).ifPresent(toLoc -> target.setToLocationId(toLoc.getId()));
            }
            if (target.getToLocationId() == null && source.getToLocationId() != null) {
                target.setToLocationId(source.getToLocationId());
            }

            if (source.getLotCode() != null) {
                Optional.ofNullable(lotMap.get(source.getLotCode())).ifPresent(lot -> target.setLotId(lot.getId()));
            }
            if (target.getLotId() == null && source.getLotId() != null) {
                target.setLotId(source.getLotId());
            }
        }

        // ID-only input must also be enriched from the local Inventory database.
        Set<Long> missingTypeItemIds = targets.stream()
                .filter(t -> StringUtils.isBlank(t.getItemType()) && t.getItemId() != null)
                .map(WmsRequestLine::getItemId)
                .collect(Collectors.toSet());

        if (!missingTypeItemIds.isEmpty()) {
            Map<Long, ItemDTO> itemsMap = mdCatalog.itemsByIds(context, missingTypeItemIds);

            Set<Long> goodsTypeIds = itemsMap.values().stream()
                    .map(ItemDTO::getGoodsTypeId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());

            Map<Long, String> categoryCodes = goodsTypeIds.isEmpty() ? Map.of() :
                    mdCatalog.categoryCodesByIds(context, goodsTypeIds);

            for (WmsRequestLine target : targets) {
                if (StringUtils.isBlank(target.getItemType()) && target.getItemId() != null) {
                    ItemDTO item = itemsMap.get(target.getItemId());
                    if (item != null && StringUtils.isNotBlank(item.getItemType())) {
                        target.setItemType(item.getItemType());
                    } else if (item != null && item.getGoodsTypeId() != null) {
                        String categoryCode = categoryCodes.get(item.getGoodsTypeId());
                        if (StringUtils.isNotBlank(categoryCode)) {
                            target.setItemType(categoryCode);
                        }
                    }
                }
            }
        }
    }

    public void enrichRequestLinesFromTransactions(RequestContext context, List<WmsRequestLine> targets, List<InvTransaction> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            WmsRequestLine target = targets.get(i);
            InvTransaction source = sources.get(i);

            if (source.getItemId() != null) target.setItemId(source.getItemId());
            if (source.getWarehouseId() != null) target.setWarehouseId(source.getWarehouseId());
            if (source.getLocationId() != null) target.setLocationId(source.getLocationId());
            if (source.getLotId() != null) target.setLotId(source.getLotId());
        }
    }

    /**
     * Bổ sung mã master data cho các response line đã có ID.
     * Mỗi loại master chỉ được tải một lần cho toàn bộ danh sách response.
     */
    public void enrichMasterDataCodes(
            RequestContext context,
            List<? extends WmsMasterDataLineDTO> lines
    ) {
        if (CollectionUtils.isEmpty(lines)) return;

        Set<Long> itemIds = lines.stream()
                .map(WmsMasterDataLineDTO::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Long> siteIds = lines.stream()
                .map(WmsMasterDataLineDTO::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Long> warehouseIds = lines.stream()
                .map(WmsMasterDataLineDTO::getWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Long> locationIds = lines.stream()
                .map(WmsMasterDataLineDTO::getLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Long> lotIds = lines.stream()
                .map(WmsMasterDataLineDTO::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemDTO> items = itemIds.isEmpty()
                ? Map.of()
                : mdCatalog.itemsByIds(context, itemIds);

        Map<Long, SiteDTO> sites = siteIds.isEmpty()
                ? Map.of()
                : mdCatalog.sitesByIds(context, siteIds);

        Map<Long, WarehouseDTO> warehouses = warehouseIds.isEmpty()
                ? Map.of()
                : mdCatalog.warehousesByIds(context, warehouseIds);

        Map<Long, WarehouseLocationDTO> locations = locationIds.isEmpty()
                ? Map.of()
                : mdCatalog.locationsByIds(context, locationIds);

        Map<Long, LotMaster> lots;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotMasterRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lots = stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity(),
                    (left, right) -> left
            ));
        }

        lines.forEach(line -> {
            ItemDTO item = line.getItemId() != null ? items.get(line.getItemId()) : null;
            line.setItemCode(item != null ? item.getCode() : null);
            line.setItemName(item != null ? item.getName() : null);

            SiteDTO site = line.getSiteId() != null ? sites.get(line.getSiteId()) : null;
            line.setSiteCode(site != null ? site.getCode() : null);

            WarehouseDTO warehouse = line.getWarehouseId() != null ? warehouses.get(line.getWarehouseId()) : null;
            line.setWarehouseCode(warehouse != null ? warehouse.getCode() : null);

            WarehouseLocationDTO location = line.getLocationId() != null ? locations.get(line.getLocationId()) : null;
            line.setLocationCode(location != null ? location.getCode() : null);

            LotMaster lot = line.getLotId() != null ? lots.get(line.getLotId()) : null;
            line.setLotCode(lot != null ? lot.getCode() : null);
        });
    }

    /** Chỉ thay metadata; giữ nguyên BigDecimal/ID từ projection gốc cho guard và phép tính tồn. */
    public List<WmsRequestLineRefProjection> enrichReferenceProjections(RequestContext context,
            List<WmsRequestLineRefProjection> sources) {
        if (sources.isEmpty()) return List.of();
        List<WmsRequestLineRefDTO> metadataRows = sources.stream()
                .map(source -> WmsRequestLineRefDTO.fromProjection(source, 0)).toList();
        mdCatalog.enrichCatalogRows(context, metadataRows);
        Method[] getters = WmsRequestLineRefProjection.class.getMethods();
        List<WmsRequestLineRefProjection> result = new ArrayList<>(sources.size());
        for (int index = 0; index < sources.size(); index++) {
            BeanWrapper source = new BeanWrapperImpl(sources.get(index));
            BeanWrapper metadata = new BeanWrapperImpl(metadataRows.get(index));
            Map<String, Object> values = new LinkedHashMap<>();
            for (Method getter : getters) {
                String property = Introspector.decapitalize(getter.getName().substring(3));
                values.put(property, REFERENCE_METADATA.contains(property)
                        ? metadata.getPropertyValue(property) : source.getPropertyValue(property));
            }
            result.add(referenceProjectionFactory.createProjection(WmsRequestLineRefProjection.class, values));
        }
        return result;
    }
}
