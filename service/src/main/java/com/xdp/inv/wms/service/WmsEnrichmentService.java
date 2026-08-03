package com.xdp.inv.wms.service;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.WarehouseLocationService;
import com.xdp.inv.wms.request.dto.WmsMasterDataLineDTO;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.model.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.CategoryClient;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.client.WarehouseLocationClient;
import com.xdp.scm_inv.sdk.dto.*;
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
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class WmsEnrichmentService {

    private final WarehouseLocationService warehouseLocationService;
    private final LotService lotService;

    private final SiteClient siteClient;
    private final WarehouseClient warehouseClient;
    private final ItemClient itemClient;
    private final WarehouseLocationClient warehouseLocationClient;
    private final CategoryClient categoryClient;

    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final LotMasterRepo lotMasterRepo;
    private final CategoryRepo categoryRepo;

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

        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : itemClient.getMapByCodes(context, itemCodes);
        Map<String, SiteDTO> siteMap = siteCodes.isEmpty() ? Map.of() : siteClient.getMapByCodes(context, siteCodes);
        Map<String, WarehouseDTO> warehouseMap = warehouseCodes.isEmpty() ? Map.of() : warehouseClient.getMapByCodes(context, warehouseCodes);
        Map<String, WarehouseResponse> locationMap = locationCodes.isEmpty() ? Map.of() :
                warehouseLocationService.findWarehouseByCodes(context, locationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getCode, Function.identity()));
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
                        .map(WarehouseResponse::getCode)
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

        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : itemClient.getMapByCodes(context, itemCodes);
        Map<String, SiteDTO> siteMap = siteCodes.isEmpty() ? Map.of() : siteClient.getMapByCodes(context, siteCodes);
        Map<String, WarehouseDTO> warehouseMap = warehouseCodes.isEmpty() ? Map.of() : warehouseClient.getMapByCodes(context, warehouseCodes);
        Map<String, WarehouseResponse> locationMap = locationCodes.isEmpty() ? Map.of() :
                warehouseLocationService.findWarehouseByCodes(context, locationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getCode, Function.identity()));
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
                        .map(WarehouseResponse::getCode)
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
            List<Category> cats = categoryRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getCateRequestCode());
            if (!cats.isEmpty()) {
                header.setCateRequestId(cats.get(0).getId());
                dto.setCateRequestId(cats.get(0).getId());
            }
        }
        
        if (header.getCateRequestId() != null) {
            dto.setCateRequestId(header.getCateRequestId());
            if (dto.getCateRequestCode() == null) {
                categoryRepo.findByCompanyIdAndId(context.getCompanyId(), header.getCateRequestId())
                        .ifPresent(cat -> dto.setCateRequestCode(cat.getCode()));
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

        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : itemClient.getMapByCodes(context, itemCodes);
        Map<String, WarehouseDTO> warehouseMap = warehouseCodes.isEmpty() ? Map.of() : warehouseClient.getMapByCodes(context, warehouseCodes);
        Map<String, WarehouseResponse> locationMap = locationCodes.isEmpty() ? Map.of() :
                warehouseLocationService.findWarehouseByCodes(context, locationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getCode, Function.identity()));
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

        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : itemClient.getMapByCodes(context, itemCodes);
        Map<String, SiteDTO> siteMap = siteCodes.isEmpty() ? Map.of() : siteClient.getMapByCodes(context, siteCodes);
        Map<String, WarehouseDTO> warehouseMap = warehouseCodes.isEmpty() ? Map.of() : warehouseClient.getMapByCodes(context, warehouseCodes);
        Map<String, WarehouseResponse> locationMap = locationCodes.isEmpty() ? Map.of() :
                warehouseLocationService.findWarehouseByCodes(context, locationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getCode, Function.identity()));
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

        // Fallback for any lines where itemType is still missing: query ItemDTO and CategoryDTO cache clients
        Set<Long> missingTypeItemIds = targets.stream()
                .filter(t -> StringUtils.isBlank(t.getItemType()) && t.getItemId() != null)
                .map(WmsRequestLine::getItemId)
                .collect(Collectors.toSet());

        if (!missingTypeItemIds.isEmpty()) {
            Map<Long, ItemDTO> itemsMap = itemClient.getMapByID(context, missingTypeItemIds);

            Set<Long> goodsTypeIds = itemsMap.values().stream()
                    .map(ItemDTO::getGoodsTypeId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());

            Map<Long, CategoryDTO> categoryMap = goodsTypeIds.isEmpty() ? Map.of() :
                    categoryClient.getMapByID(context, goodsTypeIds);

            for (WmsRequestLine target : targets) {
                if (StringUtils.isBlank(target.getItemType()) && target.getItemId() != null) {
                    ItemDTO item = itemsMap.get(target.getItemId());
                    if (item != null && StringUtils.isNotBlank(item.getItemType())) {
                        target.setItemType(item.getItemType());
                    } else if (item != null && item.getGoodsTypeId() != null) {
                        CategoryDTO cat = categoryMap.get(item.getGoodsTypeId());
                        if (cat != null && StringUtils.isNotBlank(cat.getCode())) {
                            target.setItemType(cat.getCode());
                        }
                    }
                }
            }
        }
    }

    public void enrichOperationLinesFromDTOs(RequestContext context, List<InvOperationLine> targets, List<InvTransactionDTO> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (StringUtils.isNotEmpty(source.getItemCode())) {
                target.setItemCode(source.getItemCode());
            } else if (source.getItemCode() != null) {
                itemCodes.add(source.getItemCode());
            }

            if (StringUtils.isNotEmpty(source.getLocationCode())) {
                if (target.getFromLocationCode() == null && target.getToLocationCode() == null) {
                    target.setToLocationCode(source.getLocationCode());
                } else if (target.getFromLocationCode() == null) {
                    target.setFromLocationCode(source.getLocationCode());
                } else {
                    target.setToLocationCode(source.getLocationCode());
                }
            } else if (source.getLocationCode() != null) {
                locationCodes.add(source.getLocationCode());
            }

            if (StringUtils.isNotEmpty(source.getLotCode())) {
                target.setLotCode(source.getLotCode());
            } else if (source.getLotCode() != null) {
                lotCodes.add(source.getLotCode());
            }
        }

        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : itemClient.getMapByCodes(context, itemCodes);
        Map<String, WarehouseResponse> locationMap = locationCodes.isEmpty() ? Map.of() :
                warehouseLocationService.findWarehouseByCodes(context, locationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getCode, Function.identity()));
        Map<String, LotMasterDTO> lotMap = lotCodes.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotCodes);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (StringUtils.isEmpty(target.getItemCode()) && source.getItemCode() != null) {
                Optional.ofNullable(itemMap.get(source.getItemCode()))
                        .map(ItemDTO::getCode)
                        .ifPresent(target::setItemCode);
            }
            if (source.getLocationCode() != null) {
                String resolvedLocCode = Optional.ofNullable(locationMap.get(source.getLocationCode()))
                        .map(WarehouseResponse::getCode)
                        .orElse(null);
                if (resolvedLocCode != null) {
                    if (target.getFromLocationCode() == null && target.getToLocationCode() == null) {
                        target.setToLocationCode(resolvedLocCode);
                    } else if (target.getFromLocationCode() == null) {
                        target.setFromLocationCode(resolvedLocCode);
                    } else {
                        target.setToLocationCode(resolvedLocCode);
                    }
                }
            }
            if (StringUtils.isEmpty(target.getLotCode()) && source.getLotCode() != null) {
                Optional.ofNullable(lotMap.get(source.getLotCode()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(target::setLotCode);
            }
        }
    }

    public void enrichRequestLinesFromTransactions(RequestContext context, List<WmsRequestLine> targets, List<InvTransaction> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<Long> itemIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvTransaction source = sources.get(i);
            if (source.getItemId() != null) itemIds.add(source.getItemId());
            if (source.getWarehouseId() != null) warehouseIds.add(source.getWarehouseId());
            if (source.getLocationId() != null) locationIds.add(source.getLocationId());
            if (source.getLotId() != null) lotIds.add(source.getLotId());
        }

        Map<Long, Item> itemMap;
        Map<Long, Warehouse> warehouseMap;
        Map<Long, WarehouseLocation> locationMap;
        Map<Long, LotMaster> lotMap;

        try (
                Stream<Item> itemStream = itemIds.isEmpty()
                        ? Stream.empty()
                        : itemRepo.streamAllByCompanyIdAndIdIn(
                                context.getCompanyId(),
                                itemIds
                        );
                Stream<Warehouse> warehouseStream = warehouseIds.isEmpty()
                        ? Stream.empty()
                        : warehouseRepo.streamAllByCompanyIdAndIdIn(
                                context.getCompanyId(),
                                warehouseIds
                        );
                Stream<WarehouseLocation> locationStream = locationIds.isEmpty()
                        ? Stream.empty()
                        : warehouseLocationRepo.streamAllByCompanyIdAndIdIn(
                                context.getCompanyId(),
                                locationIds
                        );
                Stream<LotMaster> lotStream = lotIds.isEmpty()
                        ? Stream.empty()
                        : lotMasterRepo.streamAllByCompanyIdAndIdIn(
                                context.getCompanyId(),
                                lotIds
                        )
        ) {
            itemMap = itemStream.collect(Collectors.toMap(
                    Item::getId,
                    Function.identity()
            ));
            warehouseMap = warehouseStream.collect(Collectors.toMap(
                    Warehouse::getId,
                    Function.identity()
            ));
            locationMap = locationStream.collect(Collectors.toMap(
                    WarehouseLocation::getId,
                    Function.identity()
            ));
            lotMap = lotStream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity()
            ));
        }

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            WmsRequestLine target = targets.get(i);
            InvTransaction source = sources.get(i);

            if (source.getItemId() != null) target.setItemId(source.getItemId());
            if (source.getWarehouseId() != null) target.setWarehouseId(source.getWarehouseId());
            if (source.getLocationId() != null) target.setLocationId(source.getLocationId());
            if (source.getLotId() != null) target.setLotId(source.getLotId());
        }
    }

    public void enrichOperationLinesFromTransactions(RequestContext context, List<InvOperationLine> targets, List<InvTransactionDTO> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (StringUtils.isNotEmpty(source.getItemCode())) {
                target.setItemCode(source.getItemCode());
            } else if (source.getItemCode() != null) {
                itemCodes.add(source.getItemCode());
            }

            if (StringUtils.isNotEmpty(source.getLocationCode())) {
                if (target.getFromLocationCode() == null && target.getToLocationCode() == null) {
                    target.setToLocationCode(source.getLocationCode());
                } else if (target.getFromLocationCode() == null) {
                    target.setFromLocationCode(source.getLocationCode());
                } else {
                    target.setToLocationCode(source.getLocationCode());
                }
            } else if (source.getLocationCode() != null) {
                locationCodes.add(source.getLocationCode());
            }

            if (StringUtils.isNotEmpty(source.getLotCode())) {
                target.setLotCode(source.getLotCode());
            } else if (source.getLotCode() != null) {
                lotCodes.add(source.getLotCode());
            }
        }

        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : itemClient.getMapByCodes(context, itemCodes);
        Map<String, WarehouseResponse> locationMap = locationCodes.isEmpty() ? Map.of() :
                warehouseLocationService.findWarehouseByCodes(context, locationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getCode, Function.identity()));
        Map<String, LotMasterDTO> lotMap = lotCodes.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotCodes);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (StringUtils.isEmpty(target.getItemCode()) && source.getItemCode() != null) {
                Optional.ofNullable(itemMap.get(source.getItemCode()))
                        .map(ItemDTO::getCode)
                        .ifPresent(target::setItemCode);
            }
            if (source.getLocationCode() != null) {
                String resolvedLocCode = Optional.ofNullable(locationMap.get(source.getLocationCode()))
                        .map(WarehouseResponse::getCode)
                        .orElse(null);
                if (resolvedLocCode != null) {
                    if (target.getFromLocationCode() == null && target.getToLocationCode() == null) {
                        target.setToLocationCode(resolvedLocCode);
                    } else if (target.getFromLocationCode() == null) {
                        target.setFromLocationCode(resolvedLocCode);
                    } else {
                        target.setToLocationCode(resolvedLocCode);
                    }
                }
            }
            if (StringUtils.isEmpty(target.getLotCode()) && source.getLotCode() != null) {
                Optional.ofNullable(lotMap.get(source.getLotCode()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(target::setLotCode);
            }
        }
    }

    public void enrichOperationLinesFromLotTransactions(RequestContext context, List<InvOperationLine> targets, List<LotTransactionDTO> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            LotTransactionDTO source = sources.get(i);

            if (StringUtils.isNotEmpty(source.getItemCode())) {
                target.setItemCode(source.getItemCode());
            } else if (source.getItemCode() != null) {
                itemCodes.add(source.getItemCode());
            }

            if (StringUtils.isNotEmpty(source.getLocationCode())) {
                if (target.getFromLocationCode() == null) {
                    target.setFromLocationCode(source.getLocationCode());
                } else {
                    target.setToLocationCode(source.getLocationCode());
                }
            } else if (source.getLocationCode() != null) {
                locationCodes.add(source.getLocationCode());
            }

            if (StringUtils.isNotEmpty(source.getLotCode())) {
                target.setLotCode(source.getLotCode());
            } else if (source.getLotCode() != null) {
                lotCodes.add(source.getLotCode());
            }
        }

        Map<String, ItemDTO> itemMap = itemCodes.isEmpty() ? Map.of() : itemClient.getMapByCodes(context, itemCodes);
        Map<String, WarehouseResponse> locationMap = locationCodes.isEmpty() ? Map.of() :
                warehouseLocationService.findWarehouseByCodes(context, locationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getCode, Function.identity()));
        Map<String, LotMasterDTO> lotMap = lotCodes.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotCodes);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            LotTransactionDTO source = sources.get(i);

            if (StringUtils.isEmpty(target.getItemCode()) && source.getItemCode() != null) {
                Optional.ofNullable(itemMap.get(source.getItemCode()))
                        .map(ItemDTO::getCode)
                        .ifPresent(target::setItemCode);
            }
            if (source.getLocationCode() != null) {
                String resolvedLocCode = Optional.ofNullable(locationMap.get(source.getLocationCode()))
                        .map(WarehouseResponse::getCode)
                        .orElse(null);
                if (resolvedLocCode != null) {
                    if (target.getFromLocationCode() == null) {
                        target.setFromLocationCode(resolvedLocCode);
                    } else {
                        target.setToLocationCode(resolvedLocCode);
                    }
                }
            }
            if (StringUtils.isEmpty(target.getLotCode()) && source.getLotCode() != null) {
                Optional.ofNullable(lotMap.get(source.getLotCode()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(target::setLotCode);
            }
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
                : itemClient.getMapByID(context, itemIds);

        Map<Long, SiteDTO> sites = siteIds.isEmpty()
                ? Map.of()
                : siteClient.getMapByID(context, siteIds);

        Map<Long, WarehouseDTO> warehouses = warehouseIds.isEmpty()
                ? Map.of()
                : warehouseClient.getMapByID(context, warehouseIds);

        Map<Long, WarehouseLocationDTO> locations = locationIds.isEmpty()
                ? Map.of()
                : warehouseLocationClient.getMapByID(context, locationIds);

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
            ItemDTO item = items.get(line.getItemId());
            line.setItemCode(item != null ? item.getCode() : null);
            line.setItemName(item != null ? item.getName() : null);

            SiteDTO site = sites.get(line.getSiteId());
            line.setSiteCode(site != null ? site.getCode() : null);

            WarehouseDTO warehouse = warehouses.get(line.getWarehouseId());
            line.setWarehouseCode(warehouse != null ? warehouse.getCode() : null);

            WarehouseLocationDTO location = locations.get(line.getLocationId());
            line.setLocationCode(location != null ? location.getCode() : null);

            LotMaster lot = lots.get(line.getLotId());
            line.setLotCode(lot != null ? lot.getCode() : null);
        });
    }
}
