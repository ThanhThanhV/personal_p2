package com.xdp.inv.service;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsEnrichmentService {

    private final ItemClient itemClient;
    private final WarehouseService warehouseService;
    private final WarehouseLocationService warehouseLocationService;
    private final LotService lotService;
    private final SiteService siteService;

    private final InvRequestHeaderRepo requestHeaderRepo;
    private final InvHeaderRepo invHeaderRepo;

    public void enrichRequestLines(RequestContext context, List<InvRequestLineDTO> lines) {
        if (CollectionUtils.isEmpty(lines)) return;

        Set<Long> itemIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (InvRequestLineDTO line : lines) {
            if (StringUtils.isEmpty(line.getItemCode()) && line.getItemId() != null) {
                itemIds.add(line.getItemId());
            }
            if (StringUtils.isEmpty(line.getWarehouseCode()) && line.getWarehouseId() != null) {
                warehouseIds.add(line.getWarehouseId());
            }
            if (StringUtils.isEmpty(line.getLocationCode()) && line.getLocationId() != null) {
                locationIds.add(line.getLocationId());
            }
            if (StringUtils.isEmpty(line.getLotCode()) && line.getLotId() != null) {
                lotIds.add(line.getLotId());
            }
        }

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByIds(context, itemIds);
        Map<Long, WarehouseDTO> warehouseMap = warehouseIds.isEmpty() ? Map.of() : warehouseService.getMapByIds(context, warehouseIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationService.getMapByIds(context, locationIds);
        Map<Long, LotMasterDTO> lotMap = lotIds.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotIds);

        for (InvRequestLineDTO line : lines) {
            if (StringUtils.isEmpty(line.getItemCode()) && line.getItemId() != null) {
                Optional.ofNullable(itemMap.get(line.getItemId()))
                        .map(ItemDTO::getCode)
                        .ifPresent(line::setItemCode);
            }
            if (StringUtils.isEmpty(line.getWarehouseCode()) && line.getWarehouseId() != null) {
                Optional.ofNullable(warehouseMap.get(line.getWarehouseId()))
                        .map(WarehouseDTO::getCode)
                        .ifPresent(line::setWarehouseCode);
            }
            if (StringUtils.isEmpty(line.getLocationCode()) && line.getLocationId() != null) {
                Optional.ofNullable(locationMap.get(line.getLocationId()))
                        .map(WarehouseLocationDTO::getCode)
                        .ifPresent(line::setLocationCode);
            }
            if (StringUtils.isEmpty(line.getLotCode()) && line.getLotId() != null) {
                Optional.ofNullable(lotMap.get(line.getLotId()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(line::setLotCode);
            }
        }
    }

    public void enrichOperationLines(RequestContext context, List<InvOperationLineDTO> lines) {
        if (CollectionUtils.isEmpty(lines)) return;

        Set<Long> itemIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (InvOperationLineDTO line : lines) {
            if (StringUtils.isEmpty(line.getItemCode()) && line.getItemId() != null) {
                itemIds.add(line.getItemId());
            }
            if (StringUtils.isEmpty(line.getFromLocationCode()) && line.getFromLocationId() != null) {
                locationIds.add(line.getFromLocationId());
            }
            if (StringUtils.isEmpty(line.getToLocationCode()) && line.getToLocationId() != null) {
                locationIds.add(line.getToLocationId());
            }
            if (StringUtils.isEmpty(line.getLotCode()) && line.getLotId() != null) {
                lotIds.add(line.getLotId());
            }
        }

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByIds(context, itemIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationService.getMapByIds(context, locationIds);
        Map<Long, LotMasterDTO> lotMap = lotIds.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotIds);

        for (InvOperationLineDTO line : lines) {
            if (StringUtils.isEmpty(line.getItemCode()) && line.getItemId() != null) {
                Optional.ofNullable(itemMap.get(line.getItemId()))
                        .map(ItemDTO::getCode)
                        .ifPresent(line::setItemCode);
            }
            if (StringUtils.isEmpty(line.getFromLocationCode()) && line.getFromLocationId() != null) {
                Optional.ofNullable(locationMap.get(line.getFromLocationId()))
                        .map(WarehouseLocationDTO::getCode)
                        .ifPresent(line::setFromLocationCode);
            }
            if (StringUtils.isEmpty(line.getToLocationCode()) && line.getToLocationId() != null) {
                Optional.ofNullable(locationMap.get(line.getToLocationId()))
                        .map(WarehouseLocationDTO::getCode)
                        .ifPresent(line::setToLocationCode);
            }
            if (StringUtils.isEmpty(line.getLotCode()) && line.getLotId() != null) {
                Optional.ofNullable(lotMap.get(line.getLotId()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(line::setLotCode);
            }
        }
    }

    public void enrichRequestHeader(RequestContext context, InvRequestHeaderDTO header) {
        if (header == null) return;
        
        if (StringUtils.isEmpty(header.getRefCode()) && header.getRefId() != null) {
            log.warn("WMS Planning Request has refId: {} but missing refCode", header.getRefId());
        }
    }

    public void enrichOperationHeader(RequestContext context, InvOperationHeaderDTO header) {
        if (header == null) return;

        if (StringUtils.isEmpty(header.getRefRequestCode()) && header.getRefRequestId() != null) {
            requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), header.getRefRequestId())
                    .map(InvRequestHeader::getCode)
                    .ifPresent(header::setRefRequestCode);
        }

        if (StringUtils.isEmpty(header.getRefVoucherCode()) && header.getRefVoucherId() != null) {
            invHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), header.getRefVoucherId())
                    .map(InvHeader::getCode)
                    .ifPresent(header::setRefVoucherCode);
        }
    }

    // ============================================================================
    // BATCH ENRICHMENT METHODS FOR LEGACY TRANSACTION DATA
    // ============================================================================

    public void enrichTransactionDTOs(RequestContext context, List<InvTransactionDTO> transactions) {
        if (CollectionUtils.isEmpty(transactions)) return;

        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (InvTransactionDTO dto : transactions) {
            if (StringUtils.isEmpty(dto.getItemCode()) && dto.getItemId() != null) {
                itemIds.add(dto.getItemId());
            }
            if (StringUtils.isEmpty(dto.getSiteCode()) && dto.getSiteId() != null) {
                siteIds.add(dto.getSiteId());
            }
            if (StringUtils.isEmpty(dto.getWarehouseCode()) && dto.getWarehouseId() != null) {
                warehouseIds.add(dto.getWarehouseId());
            }
            if (StringUtils.isEmpty(dto.getLocationCode()) && dto.getLocationId() != null) {
                locationIds.add(dto.getLocationId());
            }
            if (StringUtils.isEmpty(dto.getLotCode()) && dto.getLotId() != null) {
                lotIds.add(dto.getLotId());
            }
        }

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByIds(context, itemIds);
        Map<Long, SiteDTO> siteMap = siteIds.isEmpty() ? Map.of() : siteService.getMapByIds(context, siteIds);
        Map<Long, WarehouseDTO> warehouseMap = warehouseIds.isEmpty() ? Map.of() : warehouseService.getMapByIds(context, warehouseIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationService.getMapByIds(context, locationIds);
        Map<Long, LotMasterDTO> lotMap = lotIds.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotIds);

        for (InvTransactionDTO dto : transactions) {
            if (StringUtils.isEmpty(dto.getItemCode()) && dto.getItemId() != null) {
                Optional.ofNullable(itemMap.get(dto.getItemId()))
                        .map(ItemDTO::getCode)
                        .ifPresent(dto::setItemCode);
            }
            if (StringUtils.isEmpty(dto.getSiteCode()) && dto.getSiteId() != null) {
                Optional.ofNullable(siteMap.get(dto.getSiteId()))
                        .map(SiteDTO::getCode)
                        .ifPresent(dto::setSiteCode);
            }
            if (StringUtils.isEmpty(dto.getWarehouseCode()) && dto.getWarehouseId() != null) {
                Optional.ofNullable(warehouseMap.get(dto.getWarehouseId()))
                        .map(WarehouseDTO::getCode)
                        .ifPresent(dto::setWarehouseCode);
            }
            if (StringUtils.isEmpty(dto.getLocationCode()) && dto.getLocationId() != null) {
                Optional.ofNullable(locationMap.get(dto.getLocationId()))
                        .map(WarehouseLocationDTO::getCode)
                        .ifPresent(dto::setLocationCode);
            }
            if (StringUtils.isEmpty(dto.getLotCode()) && dto.getLotId() != null) {
                Optional.ofNullable(lotMap.get(dto.getLotId()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(dto::setLotCode);
            }
        }
    }

    public void enrichLotTransactionDTOs(RequestContext context, List<LotTransactionDTO> lotTransactions) {
        if (CollectionUtils.isEmpty(lotTransactions)) return;

        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (LotTransactionDTO dto : lotTransactions) {
            if (StringUtils.isEmpty(dto.getItemCode()) && dto.getItemId() != null) {
                itemIds.add(dto.getItemId());
            }
            if (StringUtils.isEmpty(dto.getSiteCode()) && dto.getSiteId() != null) {
                siteIds.add(dto.getSiteId());
            }
            if (StringUtils.isEmpty(dto.getWarehouseCode()) && dto.getWarehouseId() != null) {
                warehouseIds.add(dto.getWarehouseId());
            }
            if (StringUtils.isEmpty(dto.getLocationCode()) && dto.getLocationId() != null) {
                locationIds.add(dto.getLocationId());
            }
            if (StringUtils.isEmpty(dto.getLotCode()) && dto.getLotId() != null) {
                lotIds.add(dto.getLotId());
            }
        }

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByIds(context, itemIds);
        Map<Long, SiteDTO> siteMap = siteIds.isEmpty() ? Map.of() : siteService.getMapByIds(context, siteIds);
        Map<Long, WarehouseDTO> warehouseMap = warehouseIds.isEmpty() ? Map.of() : warehouseService.getMapByIds(context, warehouseIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationService.getMapByIds(context, locationIds);
        Map<Long, LotMasterDTO> lotMap = lotIds.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotIds);

        for (LotTransactionDTO dto : lotTransactions) {
            if (StringUtils.isEmpty(dto.getItemCode()) && dto.getItemId() != null) {
                Optional.ofNullable(itemMap.get(dto.getItemId()))
                        .map(ItemDTO::getCode)
                        .ifPresent(dto::setItemCode);
            }
            if (StringUtils.isEmpty(dto.getSiteCode()) && dto.getSiteId() != null) {
                Optional.ofNullable(siteMap.get(dto.getSiteId()))
                        .map(SiteDTO::getCode)
                        .ifPresent(dto::setSiteCode);
            }
            if (StringUtils.isEmpty(dto.getWarehouseCode()) && dto.getWarehouseId() != null) {
                Optional.ofNullable(warehouseMap.get(dto.getWarehouseId()))
                        .map(WarehouseDTO::getCode)
                        .ifPresent(dto::setWarehouseCode);
            }
            if (StringUtils.isEmpty(dto.getLocationCode()) && dto.getLocationId() != null) {
                Optional.ofNullable(locationMap.get(dto.getLocationId()))
                        .map(WarehouseLocationDTO::getCode)
                        .ifPresent(dto::setLocationCode);
            }
            if (StringUtils.isEmpty(dto.getLotCode()) && dto.getLotId() != null) {
                Optional.ofNullable(lotMap.get(dto.getLotId()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(dto::setLotCode);
            }
        }
    }

    public void enrichRequestLinesFromDTOs(RequestContext context, List<InvRequestLine> targets, List<InvTransactionDTO> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<Long> itemIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvRequestLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (StringUtils.isNotEmpty(source.getItemCode())) {
                target.setItemCode(source.getItemCode());
            } else if (source.getItemId() != null) {
                itemIds.add(source.getItemId());
            }

            if (StringUtils.isNotEmpty(source.getWarehouseCode())) {
                target.setWarehouseCode(source.getWarehouseCode());
            } else if (source.getWarehouseId() != null) {
                warehouseIds.add(source.getWarehouseId());
            }

            if (StringUtils.isNotEmpty(source.getLocationCode())) {
                target.setLocationCode(source.getLocationCode());
            } else if (source.getLocationId() != null) {
                locationIds.add(source.getLocationId());
            }

            if (StringUtils.isNotEmpty(source.getLotCode())) {
                target.setLotCode(source.getLotCode());
            } else if (source.getLotId() != null) {
                lotIds.add(source.getLotId());
            }
        }

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByIds(context, itemIds);
        Map<Long, WarehouseDTO> warehouseMap = warehouseIds.isEmpty() ? Map.of() : warehouseService.getMapByIds(context, warehouseIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationService.getMapByIds(context, locationIds);
        Map<Long, LotMasterDTO> lotMap = lotIds.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotIds);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvRequestLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (StringUtils.isEmpty(target.getItemCode()) && source.getItemId() != null) {
                Optional.ofNullable(itemMap.get(source.getItemId()))
                        .map(ItemDTO::getCode)
                        .ifPresent(target::setItemCode);
            }
            if (StringUtils.isEmpty(target.getWarehouseCode()) && source.getWarehouseId() != null) {
                Optional.ofNullable(warehouseMap.get(source.getWarehouseId()))
                        .map(WarehouseDTO::getCode)
                        .ifPresent(target::setWarehouseCode);
            }
            if (StringUtils.isEmpty(target.getLocationCode()) && source.getLocationId() != null) {
                Optional.ofNullable(locationMap.get(source.getLocationId()))
                        .map(WarehouseLocationDTO::getCode)
                        .ifPresent(target::setLocationCode);
            }
            if (StringUtils.isEmpty(target.getLotCode()) && source.getLotId() != null) {
                Optional.ofNullable(lotMap.get(source.getLotId()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(target::setLotCode);
            }
        }
    }

    public void enrichOperationLinesFromDTOs(RequestContext context, List<InvOperationLine> targets, List<InvTransactionDTO> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<Long> itemIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (StringUtils.isNotEmpty(source.getItemCode())) {
                target.setItemCode(source.getItemCode());
            } else if (source.getItemId() != null) {
                itemIds.add(source.getItemId());
            }

            if (StringUtils.isNotEmpty(source.getLocationCode())) {
                if (target.getFromLocationCode() == null && target.getToLocationCode() == null) {
                    target.setToLocationCode(source.getLocationCode());
                } else if (target.getFromLocationCode() == null) {
                    target.setFromLocationCode(source.getLocationCode());
                } else {
                    target.setToLocationCode(source.getLocationCode());
                }
            } else if (source.getLocationId() != null) {
                locationIds.add(source.getLocationId());
            }

            if (StringUtils.isNotEmpty(source.getLotCode())) {
                target.setLotCode(source.getLotCode());
            } else if (source.getLotId() != null) {
                lotIds.add(source.getLotId());
            }
        }

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByIds(context, itemIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationService.getMapByIds(context, locationIds);
        Map<Long, LotMasterDTO> lotMap = lotIds.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotIds);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (StringUtils.isEmpty(target.getItemCode()) && source.getItemId() != null) {
                Optional.ofNullable(itemMap.get(source.getItemId()))
                        .map(ItemDTO::getCode)
                        .ifPresent(target::setItemCode);
            }
            if (source.getLocationId() != null) {
                String resolvedLocCode = Optional.ofNullable(locationMap.get(source.getLocationId()))
                        .map(WarehouseLocationDTO::getCode)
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
            if (StringUtils.isEmpty(target.getLotCode()) && source.getLotId() != null) {
                Optional.ofNullable(lotMap.get(source.getLotId()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(target::setLotCode);
            }
        }
    }

    public void enrichRequestLinesFromTransactions(RequestContext context, List<InvRequestLine> targets, List<InvTransaction> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<Long> itemIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvRequestLine target = targets.get(i);
            InvTransaction source = sources.get(i);

            if (StringUtils.isNotEmpty(source.getItemCode())) {
                target.setItemCode(source.getItemCode());
            } else if (source.getItemId() != null) {
                itemIds.add(source.getItemId());
            }

            if (StringUtils.isNotEmpty(source.getWarehouseCode())) {
                target.setWarehouseCode(source.getWarehouseCode());
            } else if (source.getWarehouseId() != null) {
                warehouseIds.add(source.getWarehouseId());
            }

            if (StringUtils.isNotEmpty(source.getLocationCode())) {
                target.setLocationCode(source.getLocationCode());
            } else if (source.getLocationId() != null) {
                locationIds.add(source.getLocationId());
            }

            if (StringUtils.isNotEmpty(source.getLotCode())) {
                target.setLotCode(source.getLotCode());
            } else if (source.getLotId() != null) {
                lotIds.add(source.getLotId());
            }
        }

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByIds(context, itemIds);
        Map<Long, WarehouseDTO> warehouseMap = warehouseIds.isEmpty() ? Map.of() : warehouseService.getMapByIds(context, warehouseIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationService.getMapByIds(context, locationIds);
        Map<Long, LotMasterDTO> lotMap = lotIds.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotIds);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvRequestLine target = targets.get(i);
            InvTransaction source = sources.get(i);

            if (StringUtils.isEmpty(target.getItemCode()) && source.getItemId() != null) {
                Optional.ofNullable(itemMap.get(source.getItemId()))
                        .map(ItemDTO::getCode)
                        .ifPresent(target::setItemCode);
            }
            if (StringUtils.isEmpty(target.getWarehouseCode()) && source.getWarehouseId() != null) {
                Optional.ofNullable(warehouseMap.get(source.getWarehouseId()))
                        .map(WarehouseDTO::getCode)
                        .ifPresent(target::setWarehouseCode);
            }
            if (StringUtils.isEmpty(target.getLocationCode()) && source.getLocationId() != null) {
                Optional.ofNullable(locationMap.get(source.getLocationId()))
                        .map(WarehouseLocationDTO::getCode)
                        .ifPresent(target::setLocationCode);
            }
            if (StringUtils.isEmpty(target.getLotCode()) && source.getLotId() != null) {
                Optional.ofNullable(lotMap.get(source.getLotId()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(target::setLotCode);
            }
        }
    }

    public void enrichOperationLinesFromTransactions(RequestContext context, List<InvOperationLine> targets, List<InvTransaction> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<Long> itemIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            InvTransaction source = sources.get(i);

            if (StringUtils.isNotEmpty(source.getItemCode())) {
                target.setItemCode(source.getItemCode());
            } else if (source.getItemId() != null) {
                itemIds.add(source.getItemId());
            }

            if (StringUtils.isNotEmpty(source.getLocationCode())) {
                if (target.getFromLocationCode() == null && target.getToLocationCode() == null) {
                    target.setToLocationCode(source.getLocationCode());
                } else if (target.getFromLocationCode() == null) {
                    target.setFromLocationCode(source.getLocationCode());
                } else {
                    target.setToLocationCode(source.getLocationCode());
                }
            } else if (source.getLocationId() != null) {
                locationIds.add(source.getLocationId());
            }

            if (StringUtils.isNotEmpty(source.getLotCode())) {
                target.setLotCode(source.getLotCode());
            } else if (source.getLotId() != null) {
                lotIds.add(source.getLotId());
            }
        }

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByIds(context, itemIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationService.getMapByIds(context, locationIds);
        Map<Long, LotMasterDTO> lotMap = lotIds.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotIds);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            InvTransaction source = sources.get(i);

            if (StringUtils.isEmpty(target.getItemCode()) && source.getItemId() != null) {
                Optional.ofNullable(itemMap.get(source.getItemId()))
                        .map(ItemDTO::getCode)
                        .ifPresent(target::setItemCode);
            }
            if (source.getLocationId() != null) {
                String resolvedLocCode = Optional.ofNullable(locationMap.get(source.getLocationId()))
                        .map(WarehouseLocationDTO::getCode)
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
            if (StringUtils.isEmpty(target.getLotCode()) && source.getLotId() != null) {
                Optional.ofNullable(lotMap.get(source.getLotId()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(target::setLotCode);
            }
        }
    }

    public void enrichOperationLinesFromLotTransactions(RequestContext context, List<InvOperationLine> targets, List<LotTransaction> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<Long> itemIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            LotTransaction source = sources.get(i);

            if (StringUtils.isNotEmpty(source.getItemCode())) {
                target.setItemCode(source.getItemCode());
            } else if (source.getItemId() != null) {
                itemIds.add(source.getItemId());
            }

            if (StringUtils.isNotEmpty(source.getLocationCode())) {
                if (target.getFromLocationCode() == null) {
                    target.setFromLocationCode(source.getLocationCode());
                } else {
                    target.setToLocationCode(source.getLocationCode());
                }
            } else if (source.getLocationId() != null) {
                locationIds.add(source.getLocationId());
            }

            if (StringUtils.isNotEmpty(source.getLotCode())) {
                target.setLotCode(source.getLotCode());
            } else if (source.getLotId() != null) {
                lotIds.add(source.getLotId());
            }
        }

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByIds(context, itemIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationService.getMapByIds(context, locationIds);
        Map<Long, LotMasterDTO> lotMap = lotIds.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotIds);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            LotTransaction source = sources.get(i);

            if (StringUtils.isEmpty(target.getItemCode()) && source.getItemId() != null) {
                Optional.ofNullable(itemMap.get(source.getItemId()))
                        .map(ItemDTO::getCode)
                        .ifPresent(target::setItemCode);
            }
            if (source.getLocationId() != null) {
                String resolvedLocCode = Optional.ofNullable(locationMap.get(source.getLocationId()))
                        .map(WarehouseLocationDTO::getCode)
                        .orElse(null);
                if (resolvedLocCode != null) {
                    if (target.getFromLocationCode() == null) {
                        target.setFromLocationCode(resolvedLocCode);
                    } else {
                        target.setToLocationCode(resolvedLocCode);
                    }
                }
            }
            if (StringUtils.isEmpty(target.getLotCode()) && source.getLotId() != null) {
                Optional.ofNullable(lotMap.get(source.getLotId()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(target::setLotCode);
            }
        }
    }
}
