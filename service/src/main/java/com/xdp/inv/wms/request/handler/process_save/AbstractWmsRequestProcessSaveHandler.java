package com.xdp.inv.wms.request.handler.process_save;

import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.*;
import com.xdp.inv.wms.request.dto.WmsReference;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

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
    protected ItemClient itemClient;

    @Autowired
    protected WarehouseClient warehouseClient;

    @Autowired
    protected SiteClient siteClient;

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
        }

        // Nạp lô dữ liệu tham chiếu
        WmsReference reference = loadReferencesBatch(context, itemIds, itemCodes, warehouseIds, warehouseCodes, locationIds, locationCodes, siteIds, siteCodes);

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
            ItemDTO itemDTO = null;
            if (lineDTO.getItemId() != null) itemDTO = reference.getItemMap().get(lineDTO.getItemId());
            else if (StringUtils.isNotBlank(lineDTO.getItemCode())) itemDTO = reference.getItemCodeMap().get(lineDTO.getItemCode());

            if (isValidateItem() && itemDTO == null) {
                handleInfoMessages(true, infoMessagesMap, lineId, "itemCode",
                        ApplicationConstants.ValidationCode.wms_request_line_validate_not_found_item_code);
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

            // 3. Validate Location Leaf Nodes
            if (isValidateLocation()) {
                if (lineDTO.getLocationId() != null || StringUtils.isNotBlank(lineDTO.getLocationCode())) {
                    WarehouseLocation loc = lineDTO.getLocationId() != null ? reference.getLocationMap().get(lineDTO.getLocationId()) : reference.getLocationCodeMap().get(lineDTO.getLocationCode());
                    if (loc == null || !Boolean.TRUE.equals(loc.getIsLeaf())) {
                        handleInfoMessages(true, infoMessagesMap, lineId, "locationCode", ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
                    }
                }
                if (lineDTO.getToLocationId() != null || StringUtils.isNotBlank(lineDTO.getToLocationCode())) {
                    WarehouseLocation toLoc = lineDTO.getToLocationId() != null ? reference.getLocationMap().get(lineDTO.getToLocationId()) : reference.getLocationCodeMap().get(lineDTO.getToLocationCode());
                    if (toLoc == null || !Boolean.TRUE.equals(toLoc.getIsLeaf())) {
                        handleInfoMessages(true, infoMessagesMap, lineId, "toLocationCode", ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
                    }
                }
            }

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

    protected WmsReference loadReferencesBatch(
            RequestContext context,
            Set<Long> itemIds,
            Set<String> itemCodes,
            Set<Long> warehouseIds,
            Set<String> warehouseCodes,
            Set<Long> locationIds,
            Set<String> locationCodes,
            Set<Long> siteIds,
            Set<String> siteCodes
    ) {
        WmsReference reference = new WmsReference();

        if (!itemIds.isEmpty()) {
            Map<Long, ItemDTO> items = itemClient.getCacheByIds(context, itemIds);
            if (items != null) {
                reference.setItemMap(items);
                items.values().forEach(i -> {
                    if (StringUtils.isNotBlank(i.getCode())) reference.getItemCodeMap().put(i.getCode(), i);
                });
            }
        }
        if (!itemCodes.isEmpty()) {
            Map<String, ItemDTO> itemsByCode = itemClient.getMapByCodes(context, itemCodes);
            if (itemsByCode != null) {
                reference.getItemCodeMap().putAll(itemsByCode);
                itemsByCode.values().forEach(i -> {
                    if (i.getId() != null) reference.getItemMap().put(i.getId(), i);
                });
            }
        }
        if (!warehouseIds.isEmpty()) {
            Map<Long, WarehouseDTO> warehouses = warehouseClient.getCacheByIds(context, warehouseIds);
            if (warehouses != null) {
                reference.setWarehouseMap(warehouses);
                warehouses.values().forEach(w -> {
                    if (StringUtils.isNotBlank(w.getCode())) reference.getWarehouseCodeMap().put(w.getCode(), w);
                    if (w.getSiteId() != null) siteIds.add(w.getSiteId());
                });
            }
        }
        if (!warehouseCodes.isEmpty()) {
            Map<String, WarehouseDTO> whsByCode = warehouseClient.getMapByCodes(context, warehouseCodes);
            if (whsByCode != null) {
                reference.getWarehouseCodeMap().putAll(whsByCode);
                whsByCode.values().forEach(w -> {
                    if (w.getId() != null) reference.getWarehouseMap().put(w.getId(), w);
                    if (w.getSiteId() != null) siteIds.add(w.getSiteId());
                });
            }
        }
        if (!siteIds.isEmpty()) {
            Map<Long, SiteDTO> sites = siteClient.getCacheByIds(context, siteIds);
            if (sites != null) {
                reference.setSiteMap(sites);
                sites.values().forEach(s -> {
                    if (StringUtils.isNotBlank(s.getCode())) reference.getSiteCodeMap().put(s.getCode(), s);
                });
            }
        }
        if (!locationIds.isEmpty()) {
            List<WarehouseLocation> locations = warehouseLocationRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), locationIds);
            if (!ObjectUtils.isEmpty(locations)) {
                locations.forEach(l -> {
                    reference.getLocationMap().put(l.getId(), l);
                    if (StringUtils.isNotBlank(l.getCode())) reference.getLocationCodeMap().put(l.getCode(), l);
                });
            }
        }
        if (!locationCodes.isEmpty()) {
            try (java.util.stream.Stream<WarehouseLocation> locStream = warehouseLocationRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), locationCodes)) {
                locStream.forEach(l -> {
                    if (l.getId() != null) reference.getLocationMap().put(l.getId(), l);
                    if (StringUtils.isNotBlank(l.getCode())) reference.getLocationCodeMap().put(l.getCode(), l);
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
