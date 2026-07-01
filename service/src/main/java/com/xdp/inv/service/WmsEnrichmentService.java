package com.xdp.inv.service;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.model.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsEnrichmentService {

    private final WarehouseLocationService warehouseLocationService;
    private final LotService lotService;

    private final SiteClient siteClient;
    private final WarehouseClient warehouseClient;
    private final ItemClient itemClient;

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

    public void enrichRequestLinesFromDTOs(RequestContext context, List<InvRequestLine> targets, List<InvTransactionDTO> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvRequestLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (StringUtils.isNotEmpty(source.getItemCode())) {
                target.setItemCode(source.getItemCode());
            } else if (source.getItemCode() != null) {
                itemCodes.add(source.getItemCode());
            }

            if (StringUtils.isNotEmpty(source.getWarehouseCode())) {
                target.setWarehouseCode(source.getWarehouseCode());
            } else if (source.getWarehouseCode() != null) {
                warehouseCodes.add(source.getWarehouseCode());
            }

            if (StringUtils.isNotEmpty(source.getLocationCode())) {
                target.setLocationCode(source.getLocationCode());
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
        Map<String, WarehouseDTO> warehouseMap = warehouseCodes.isEmpty() ? Map.of() : warehouseClient.getMapByCodes(context, warehouseCodes);
        Map<String, WarehouseResponse> locationMap = locationCodes.isEmpty() ? Map.of() :
                warehouseLocationService.findWarehouseByCodes(context, locationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getCode, Function.identity()));
        Map<String, LotMasterDTO> lotMap = lotCodes.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotCodes);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvRequestLine target = targets.get(i);
            InvTransactionDTO source = sources.get(i);

            if (StringUtils.isEmpty(target.getItemCode()) && source.getItemCode() != null) {
                Optional.ofNullable(itemMap.get(source.getItemCode()))
                        .map(ItemDTO::getCode)
                        .ifPresent(target::setItemCode);
            }
            if (StringUtils.isEmpty(target.getWarehouseCode()) && source.getWarehouseCode() != null) {
                Optional.ofNullable(warehouseMap.get(source.getWarehouseCode()))
                        .map(WarehouseDTO::getCode)
                        .ifPresent(target::setWarehouseCode);
            }
            if (StringUtils.isEmpty(target.getLocationCode()) && source.getLocationCode() != null) {
                Optional.ofNullable(locationMap.get(source.getLocationCode()))
                        .map(WarehouseResponse::getCode)
                        .ifPresent(target::setLocationCode);
            }
            if (StringUtils.isEmpty(target.getLotCode()) && source.getLotCode() != null) {
                Optional.ofNullable(lotMap.get(source.getLotCode()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(target::setLotCode);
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

    public void enrichRequestLinesFromTransactions(RequestContext context, List<InvRequestLine> targets, List<InvTransaction> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvRequestLine target = targets.get(i);
            InvTransaction source = sources.get(i);

            if (StringUtils.isNotEmpty(source.getItemCode())) {
                target.setItemCode(source.getItemCode());
            } else if (source.getItemCode() != null) {
                itemCodes.add(source.getItemCode());
            }

            if (StringUtils.isNotEmpty(source.getWarehouseCode())) {
                target.setWarehouseCode(source.getWarehouseCode());
            } else if (source.getWarehouseCode() != null) {
                warehouseCodes.add(source.getWarehouseCode());
            }

            if (StringUtils.isNotEmpty(source.getLocationCode())) {
                target.setLocationCode(source.getLocationCode());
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
        Map<String, WarehouseDTO> warehouseMap = warehouseCodes.isEmpty() ? Map.of() : warehouseClient.getMapByCodes(context, warehouseCodes);
        Map<String, WarehouseResponse> locationMap = locationCodes.isEmpty() ? Map.of() :
                warehouseLocationService.findWarehouseByCodes(context, locationCodes)
                        .collect(Collectors.toMap(WarehouseResponse::getCode, Function.identity()));
        Map<String, LotMasterDTO> lotMap = lotCodes.isEmpty() ? Map.of() : lotService.getLotMasterDTOsByMap(context, lotCodes);

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvRequestLine target = targets.get(i);
            InvTransaction source = sources.get(i);

            if (StringUtils.isEmpty(target.getItemCode()) && source.getItemCode() != null) {
                Optional.ofNullable(itemMap.get(source.getItemCode()))
                        .map(ItemDTO::getCode)
                        .ifPresent(target::setItemCode);
            }
            if (StringUtils.isEmpty(target.getWarehouseCode()) && source.getWarehouseCode() != null) {
                Optional.ofNullable(warehouseMap.get(source.getWarehouseCode()))
                        .map(WarehouseDTO::getCode)
                        .ifPresent(target::setWarehouseCode);
            }
            if (StringUtils.isEmpty(target.getLocationCode()) && source.getLocationCode() != null) {
                Optional.ofNullable(locationMap.get(source.getLocationCode()))
                        .map(WarehouseResponse::getCode)
                        .ifPresent(target::setLocationCode);
            }
            if (StringUtils.isEmpty(target.getLotCode()) && source.getLotCode() != null) {
                Optional.ofNullable(lotMap.get(source.getLotCode()))
                        .map(LotMasterDTO::getCode)
                        .ifPresent(target::setLotCode);
            }
        }
    }

    public void enrichOperationLinesFromTransactions(RequestContext context, List<InvOperationLine> targets, List<InvTransaction> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            InvTransaction source = sources.get(i);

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
            InvTransaction source = sources.get(i);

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

    public void enrichOperationLinesFromLotTransactions(RequestContext context, List<InvOperationLine> targets, List<LotTransaction> sources) {
        if (CollectionUtils.isEmpty(targets) || CollectionUtils.isEmpty(sources)) return;

        Set<String> itemCodes = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (int i = 0; i < Math.min(targets.size(), sources.size()); i++) {
            InvOperationLine target = targets.get(i);
            LotTransaction source = sources.get(i);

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
            LotTransaction source = sources.get(i);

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
}
