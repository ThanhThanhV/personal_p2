package com.xdp.inv.wms.request.handler.process_save;

import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.wms.request.dto.WmsReference;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.*;
import java.util.stream.Stream;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

/**
 * Lớp Cơ Sở Abstract Base Handler cho việc Gom dữ liệu, Validate và Lưu dữ liệu (process_save).
 * Thiết kế tối ưu (Two-Pass Validator):
 * - Vòng lặp 1: Chỉ thu thập ID phục vụ nạp lô (Batch Loading).
 * - Vòng lặp 2: Chạy toàn bộ các nghiệp vụ validate (Common, Reference, và Custom Line).
 */
@Slf4j
public abstract class AbstractWmsRequestProcessSaveHandler implements WmsRequestProcessSaveHandler {

    @Autowired
    protected ItemRepo itemRepo;

    @Autowired
    protected WarehouseRepo warehouseRepo;

    @Autowired
    protected SiteRepo siteRepo;

    @Autowired
    protected WarehouseLocationRepo warehouseLocationRepo;

    @Autowired
    protected LotMasterRepo lotMasterRepo;

    @Autowired
    protected ItemService itemService;

    @Autowired
    protected WarehouseService warehouseService;

    @Autowired
    protected SiteService siteService;

    // --- TEMPLATE METHOD VALIDATION FLAGS (OVERRIDABLE BY SUBCLASSES) ---
    protected boolean isValidateItem() {
        return true;
    }

    protected boolean isValidateWarehouse() {
        return true;
    }

    protected boolean isValidateSite() {
        return true;
    }

    protected boolean isValidateQuantity() {
        return true;
    }

    protected boolean isValidateUnit() {
        return true;
    }

    protected boolean isValidateLocation() {
        return true;
    }

    @Override
    public Map<Long, List<InfoMessageDTO>> validate(RequestContext context, WmsRequestHeaderDTO headerDTO, List<WmsRequestLineDTO> lineDTOs, boolean showError) {
        Map<Long, List<InfoMessageDTO>> infoMessagesMap = new HashMap<>();

        if (headerDTO == null) {
            handleInfoMessages(true, infoMessagesMap, 0L, "header", ApplicationConstants.ValidationCode.lot_inv_header_not_found);
            if (showError) {
                throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_blank_header);
            }
            return infoMessagesMap;
        }

        if (ObjectUtils.isEmpty(lineDTOs)) {
            handleInfoMessages(true, infoMessagesMap, 0L, "lines",
                    ApplicationConstants.ValidationCode.wms_request_validate_not_blank_lines);
            if (showError) {
                throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_blank_lines);
            }
            return infoMessagesMap;
        }

        // VÒNG LẶP 1: Thu thập Code / ID thực thể
        Set<Long> itemIds = new HashSet<>();
        Set<String> itemCodes = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<String> locationCodes = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (WmsRequestLineDTO lineDTO : lineDTOs) {
            if (lineDTO.getItemId() != null) itemIds.add(lineDTO.getItemId());
            if (StringUtils.isNotBlank(lineDTO.getItemCode())) itemCodes.add(lineDTO.getItemCode());

            if (lineDTO.getWarehouseId() != null) warehouseIds.add(lineDTO.getWarehouseId());
            if (StringUtils.isNotBlank(lineDTO.getWarehouseCode())) warehouseCodes.add(lineDTO.getWarehouseCode());

            if (lineDTO.getToWarehouseId() != null) warehouseIds.add(lineDTO.getToWarehouseId());
            if (StringUtils.isNotBlank(lineDTO.getToWarehouseCode())) warehouseCodes.add(lineDTO.getToWarehouseCode());

            if (lineDTO.getLocationId() != null) locationIds.add(lineDTO.getLocationId());
            if (StringUtils.isNotBlank(lineDTO.getLocationCode())) locationCodes.add(lineDTO.getLocationCode());

            if (lineDTO.getToLocationId() != null) locationIds.add(lineDTO.getToLocationId());
            if (StringUtils.isNotBlank(lineDTO.getToLocationCode())) locationCodes.add(lineDTO.getToLocationCode());

            if (lineDTO.getSiteId() != null) siteIds.add(lineDTO.getSiteId());
            if (StringUtils.isNotBlank(lineDTO.getSiteCode())) siteCodes.add(lineDTO.getSiteCode());

            if (lineDTO.getToSiteId() != null) siteIds.add(lineDTO.getToSiteId());
            if (StringUtils.isNotBlank(lineDTO.getToSiteCode())) siteCodes.add(lineDTO.getToSiteCode());

            if (lineDTO.getLotId() != null) lotIds.add(lineDTO.getLotId());
            if (StringUtils.isNotBlank(lineDTO.getLotCode())) lotCodes.add(lineDTO.getLotCode());
        }

        // Nạp lô dữ liệu tham chiếu
        WmsReference reference = loadReferencesBatch(
                context,
                itemIds,
                itemCodes,
                warehouseIds,
                warehouseCodes,
                locationIds,
                locationCodes,
                siteIds,
                siteCodes,
                lotIds,
                lotCodes
        );

        // VÒNG LẶP 2: Validate toàn diện trên DTOs
        for (int i = 0; i < lineDTOs.size(); i++) {
            WmsRequestLineDTO lineDTO = lineDTOs.get(i);
            Long lineId = lineDTO.getId() != null ? lineDTO.getId() : (long) (i + 1);

            // 1. Validate Base Common
            if (isValidateQuantity()) {
                if (lineDTO.getReqQuantity() == null || lineDTO.getReqQuantity() <= 0) {
                    handleInfoMessages(true, infoMessagesMap, lineId, "reqQuantity", ApplicationConstants.ValidationCode.invalid_request);
                }
            }

            if (isValidateUnit()) {
                if (StringUtils.isBlank(lineDTO.getUnit())) {
                    handleInfoMessages(true, infoMessagesMap, lineId, "unit", ApplicationConstants.ValidationCode.invalid_request);
                }
            }

            if (isValidateItem() && lineDTO.getItemId() == null && StringUtils.isBlank(lineDTO.getItemCode())) {
                handleInfoMessages(true, infoMessagesMap, lineId, "itemCode", ApplicationConstants.ValidationCode.invalid_request);
            }

            if (isValidateWarehouse()) {
                if (lineDTO.getWarehouseId() == null && StringUtils.isBlank(lineDTO.getWarehouseCode())
                        && lineDTO.getToWarehouseId() == null && StringUtils.isBlank(lineDTO.getToWarehouseCode())) {
                    handleInfoMessages(true, infoMessagesMap, lineId, "warehouseCode", ApplicationConstants.ValidationCode.invalid_request);
                }
            }

            // 2. Validate Item & Unit
            // Use the business code when supplied, consistently with line enrichment.
            ItemDTO itemDTO = StringUtils.isNotBlank(lineDTO.getItemCode())
                    ? reference.getItemCodeMap().get(lineDTO.getItemCode())
                    : reference.getItemMap().get(lineDTO.getItemId());

            if (isValidateItem() && itemDTO == null) {
                handleInfoMessages(true, infoMessagesMap, lineId, "itemCode",
                        ApplicationConstants.ValidationCode.wms_request_line_validate_not_found_item_code,
                        lineDTO.getLineNo() != null ? lineDTO.getLineNo() : i + 1,
                        StringUtils.isNotBlank(lineDTO.getItemCode()) ? lineDTO.getItemCode() : "-");
            }

            if (itemDTO != null) {
                if (Objects.equals(itemDTO.getStatus(), ApplicationConstants.STATUS_INACTIVE)) {
                    if (showError) {
                        throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_inactive,
                                itemDTO.getCode());
                    }
                    handleInfoMessages(true, infoMessagesMap, lineId, "itemCode",
                            ApplicationConstants.ValidationCode.item_validate_inactive, itemDTO.getCode());
                }
                lineDTO.setItemId(itemDTO.getId());
                lineDTO.setItemCode(itemDTO.getCode());
            }

            if (isValidateUnit() && itemDTO != null) {
                Set<String> allowedUnits = new HashSet<>();
                if (StringUtils.isNotBlank(itemDTO.getUnit())) allowedUnits.add(itemDTO.getUnit());
                if (ObjectUtils.isNotEmpty(itemDTO.getExchanges())) {
                    itemDTO.getExchanges().forEach(e -> {
                        if (StringUtils.isNotBlank(e.getFromUnit())) allowedUnits.add(e.getFromUnit());
                        if (StringUtils.isNotBlank(e.getToUnit())) allowedUnits.add(e.getToUnit());
                    });
                }

                if (StringUtils.isNotBlank(lineDTO.getUnit()) && !allowedUnits.contains(lineDTO.getUnit())) {
                    handleInfoMessages(true, infoMessagesMap, lineId, "unit", ApplicationConstants.ValidationCode.transaction_validate_not_found_unit);
                }
            }

            // 3. Validate the complete site -> warehouse -> leaf-location relationship.
            // Location remains optional for planning requests, but when supplied it must be
            // a valid storage location under the selected warehouse/site.
            validateStorageScope(lineDTO, reference, lineId, infoMessagesMap, false);
            validateStorageScope(lineDTO, reference, lineId, infoMessagesMap, true);

            // 4. Custom validation
            validateLineCustom(context, headerDTO, lineDTO, reference, lineId, infoMessagesMap, showError);
        }

        if (ObjectUtils.isNotEmpty(infoMessagesMap)) {
            if (showError) {
                List<InfoMessageDTO> allMessages = infoMessagesMap.values().stream().flatMap(List::stream).toList();
                if (!allMessages.isEmpty()) {
                    String firstMsg = allMessages.getFirst().getMessage();
                    log.error("WMS Request ProcessSave Validation Error for {}: {}", headerDTO.getCode(), firstMsg);
                    throw new BusinessException(firstMsg);
                }
            }
        }
        return infoMessagesMap;
    }

    private void validateStorageScope(
            WmsRequestLineDTO lineDTO,
            WmsReference reference,
            Long lineId,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            boolean target
    ) {
        Long warehouseId = target ? lineDTO.getToWarehouseId() : lineDTO.getWarehouseId();
        String warehouseCode = target ? lineDTO.getToWarehouseCode() : lineDTO.getWarehouseCode();
        Long siteId = target ? lineDTO.getToSiteId() : lineDTO.getSiteId();
        String siteCode = target ? lineDTO.getToSiteCode() : lineDTO.getSiteCode();
        Long locationId = target ? lineDTO.getToLocationId() : lineDTO.getLocationId();
        String locationCode = target ? lineDTO.getToLocationCode() : lineDTO.getLocationCode();
        String warehouseField = target ? "toWarehouseCode" : "warehouseCode";
        String siteField = target ? "toSiteCode" : "siteCode";
        String locationField = target ? "toLocationCode" : "locationCode";

        boolean hasWarehouse = warehouseId != null || StringUtils.isNotBlank(warehouseCode);
        boolean hasSite = siteId != null || StringUtils.isNotBlank(siteCode);
        boolean hasLocation = locationId != null || StringUtils.isNotBlank(locationCode);
        if (!hasWarehouse && !hasSite && !hasLocation) {
            return;
        }

        WarehouseDTO warehouse = warehouseId != null
                ? reference.getWarehouseMap().get(warehouseId)
                : reference.getWarehouseCodeMap().get(warehouseCode);
        if (hasWarehouse && warehouse == null) {
            handleInfoMessages(true, infoMessages, lineId, warehouseField,
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found);
            return;
        }

        SiteDTO site = siteId != null
                ? reference.getSiteMap().get(siteId)
                : reference.getSiteCodeMap().get(siteCode);
        if (hasSite && site == null) {
            handleInfoMessages(true, infoMessages, lineId, siteField,
                    ApplicationConstants.ValidationCode.inv_header_validate_not_found_site);
            return;
        }
        if (warehouse != null && site != null
                && !Objects.equals(warehouse.getSiteId(), site.getId())) {
            handleInfoMessages(true, infoMessages, lineId, warehouseField,
                    ApplicationConstants.ValidationCode.warehouse_validate_not_equals_site_id);
            return;
        }
        if (!hasLocation || !isValidateLocation()) {
            return;
        }

        WarehouseLocation location = locationId != null
                ? reference.getLocationMap().get(locationId)
                : reference.getLocationCodeMap().get(locationCode);
        if (location == null) {
            handleInfoMessages(true, infoMessages, lineId, locationField,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
            return;
        }
        if (warehouse != null && !Objects.equals(location.getWarehouseId(), warehouse.getId())) {
            handleInfoMessages(true, infoMessages, lineId, locationField,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
            return;
        }
        if (site != null && !Boolean.TRUE.equals(site.getIsLocation())) {
            handleInfoMessages(true, infoMessages, lineId, locationField,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
            return;
        }
        if (!Boolean.TRUE.equals(location.getIsLeaf())) {
            handleInfoMessages(true, infoMessages, lineId, locationField,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
            return;
        }
        if (warehouse != null
                && StringUtils.isNotBlank(warehouse.getMaxLocationType())
                && StringUtils.isNotBlank(location.getType())
                && !ApplicationConstants.WarehouseType.fromValue(warehouse.getMaxLocationType())
                .allowType(ApplicationConstants.WarehouseType.fromValue(location.getType()))) {
            handleInfoMessages(true, infoMessages, lineId, locationField,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_type_exceeding_level,
                    warehouse.getMaxLocationType());
        }
    }

    protected WmsReference loadReferencesBatch(
            RequestContext context,
            Set<Long> itemIds,
            Set<String> itemCodes,
            Set<Long> warehouseIds,
            Set<String> warehouseCodes,
            Set<Long> locationIds,
            Set<String> locationCodes,
            Set<Long> siteIds,
            Set<String> siteCodes,
            Set<Long> lotIds,
            Set<String> lotCodes
    ) {
        WmsReference reference = new WmsReference();

        if (!itemIds.isEmpty()) {
            // Validation must use this Inventory database, not cache presence or a remote environment.
            Map<Long, ItemDTO> items = itemService.findMapByIds(context, itemIds);
            if (items != null) {
                reference.getItemMap().putAll(items);
                items.values().forEach(i -> {
                    if (StringUtils.isNotBlank(i.getCode())) reference.getItemCodeMap().put(i.getCode(), i);
                });
            }
        }
        if (!itemCodes.isEmpty()) {
            Map<String, ItemDTO> itemsByCode = itemService.findMapByCodes(context, itemCodes);
            if (itemsByCode != null) {
                reference.getItemCodeMap().putAll(itemsByCode);
                itemsByCode.values().forEach(i -> {
                    if (i.getId() != null) reference.getItemMap().put(i.getId(), i);
                });
            }
        }
        if (!warehouseIds.isEmpty()) {
            Map<Long, WarehouseDTO> warehouses = warehouseService.findMapByIds(context, warehouseIds);
            if (warehouses != null) {
                reference.getWarehouseMap().putAll(warehouses);
                warehouses.values().forEach(w -> {
                    if (StringUtils.isNotBlank(w.getCode())) reference.getWarehouseCodeMap().put(w.getCode(), w);
                    if (w.getSiteId() != null) siteIds.add(w.getSiteId());
                });
            }
        }
        if (!warehouseCodes.isEmpty()) {
            Map<String, WarehouseDTO> whsByCode = warehouseService.findMapByCodes(context, warehouseCodes);
            if (whsByCode != null) {
                reference.getWarehouseCodeMap().putAll(whsByCode);
                whsByCode.values().forEach(w -> {
                    if (w.getId() != null) reference.getWarehouseMap().put(w.getId(), w);
                    if (w.getSiteId() != null) siteIds.add(w.getSiteId());
                });
            }
        }
        if (!siteIds.isEmpty()) {
            Map<Long, SiteDTO> sites = siteService.findMapByIds(context, siteIds);
            if (sites != null) {
                reference.getSiteMap().putAll(sites);
                sites.values().forEach(s -> {
                    if (StringUtils.isNotBlank(s.getCode())) reference.getSiteCodeMap().put(s.getCode(), s);
                });
            }
        }
        if (!locationIds.isEmpty()) {
            try (Stream<WarehouseLocation> locations =
                         warehouseLocationRepo.streamAllByCompanyIdAndIdIn(
                                 context.getCompanyId(), locationIds)) {
                locations.forEach(l -> {
                    reference.getLocationMap().put(l.getId(), l);
                    if (StringUtils.isNotBlank(l.getCode())) reference.getLocationCodeMap().put(l.getCode(), l);
                });
            }
        }
        if (!locationCodes.isEmpty()) {
            try (Stream<WarehouseLocation> locStream = warehouseLocationRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), locationCodes)) {
                locStream.forEach(l -> {
                    if (l.getId() != null) reference.getLocationMap().put(l.getId(), l);
                    if (StringUtils.isNotBlank(l.getCode())) reference.getLocationCodeMap().put(l.getCode(), l);
                });
            }
        }

        if (!lotIds.isEmpty()) {
            try (Stream<com.xdp.inv.model.LotMaster> lots = lotMasterRepo
                    .streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
                lots.forEach(lot -> {
                    reference.getLotMap().put(lot.getId(), lot);
                    if (StringUtils.isNotBlank(lot.getCode())) {
                        reference.getLotCodeMap().put(lot.getCode(), lot);
                    }
                });
            }
        }
        if (!siteCodes.isEmpty()) {
            Map<String, SiteDTO> sitesByCode = siteService.findMapByCodes(context, siteCodes);
            if (sitesByCode != null) {
                reference.getSiteCodeMap().putAll(sitesByCode);
                sitesByCode.values().forEach(site -> {
                    if (site.getId() != null) {
                        reference.getSiteMap().put(site.getId(), site);
                    }
                });
            }
        }
        if (!lotCodes.isEmpty()) {
            try (Stream<com.xdp.inv.model.LotMaster> lots = lotMasterRepo
                    .findByCompanyIdAndCodeIn(context.getCompanyId(), lotCodes)) {
                lots.forEach(lot -> {
                    reference.getLotMap().put(lot.getId(), lot);
                    if (StringUtils.isNotBlank(lot.getCode())) {
                        reference.getLotCodeMap().put(lot.getCode(), lot);
                    }
                });
            }
        }

        return reference;
    }

    protected abstract void validateLineCustom(
            RequestContext context,
            WmsRequestHeaderDTO headerDTO,
            WmsRequestLineDTO lineDTO,
            WmsReference ref,
            Long lineId,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            boolean showError
    );

}
