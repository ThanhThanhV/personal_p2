package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.request.TransferSourceAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceOptionsRequest;
import com.xdp.inv.dto.response.TransferLotAvailabilityResponse;
import com.xdp.inv.dto.response.TransferSourceCandidateResponse;
import com.xdp.inv.dto.response.TransferSourceAvailabilityResponse;
import com.xdp.inv.dto.response.TransferWarehouseBalanceResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Cung cấp snapshot tồn nguồn cho UI TRANSFER.
 *
 * <p>TRANSFER chỉ được phép lấy lượng nhỏ hơn hoặc bằng cả tồn lô và tồn
 * item_warehouse, vì vậy lượng UI có thể nhập là min(hai nguồn). Quy đổi đơn
 * vị dùng đúng đồ thị và công thức của {@link TransferV2TransactionBusiness}
 * để kết quả hiển thị không lệch với bước lưu giao dịch.</p>
 */
@Service
@RequiredArgsConstructor
public class TransferSourceAvailabilityService {

    static final int MAX_BATCH_SIZE = 200;

    private final ItemRepo itemRepo;
    private final ItemWarehouseRepo itemWarehouseRepo;
    private final LotMasterRepo lotMasterRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final SiteRepo siteRepo;
    private final ItemExchangeService itemExchangeService;

    @Transactional(readOnly = true)
    public List<TransferSourceAvailabilityResponse> getSourceOptions(
            RequestContext context,
            TransferSourceOptionsRequest request
    ) {
        if (context == null || request == null
                || (!hasReference(request.getItemCode(), request.getItemId())
                    && !hasReference(request.getSiteCode(), request.getSiteId())
                    && !hasReference(request.getWarehouseCode(), request.getWarehouseId())
                    && !hasReference(request.getLocationCode(), request.getLocationId()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        if (!hasReference(request.getItemCode(), request.getItemId())
                && ObjectUtils.isNotEmpty(request.getUnit())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        int limit = request.getLimit() == null ? 100 : request.getLimit();
        if (limit < 1 || limit > MAX_BATCH_SIZE) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }

        Long companyId = context.getCompanyId();
        Item selectedItem = resolveItem(
                companyId, request.getItemCode(), request.getItemId(), false);
        Site selectedSite = resolveSite(
                companyId, request.getSiteCode(), request.getSiteId(), false);
        WarehouseLocation selectedLocation = resolveLocationReference(
                companyId, request.getLocationCode(), request.getLocationId(), false);
        Warehouse selectedWarehouse = resolveWarehouse(
                companyId, request.getWarehouseCode(), request.getWarehouseId(), false);
        if (selectedLocation != null) {
            Warehouse locationWarehouse = resolveWarehouse(
                    companyId, null, selectedLocation.getWarehouseId(), true);
            if (selectedWarehouse != null
                    && !Objects.equals(selectedWarehouse.getId(), locationWarehouse.getId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
            selectedWarehouse = locationWarehouse;
        }
        if (selectedWarehouse != null) {
            Site warehouseSite = resolveSite(
                    companyId, null, selectedWarehouse.getSiteId(), true);
            if (selectedSite != null && !Objects.equals(selectedSite.getId(), warehouseSite.getId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_validate_not_equals_site_id);
            }
            selectedSite = warehouseSite;
        }

        List<TransferSourceCandidateResponse> candidates =
                itemWarehouseRepo.findTransferSourceCandidates(
                        companyId,
                        selectedItem == null ? null : selectedItem.getId(),
                        selectedSite == null ? null : selectedSite.getId(),
                        selectedWarehouse == null ? null : selectedWarehouse.getId(),
                        selectedLocation == null ? null : selectedLocation.getId(),
                        ApplicationConstants.STATUS_ACTIVE,
                        PageRequest.of(0, limit));
        if (candidates.isEmpty()) {
            return List.of();
        }

        List<TransferSourceAvailabilityRequest> exactRequests = candidates.stream()
                .map(candidate -> TransferSourceAvailabilityRequest.builder()
                        .checkId(request.getCheckId())
                        .invHeaderId(request.getInvHeaderId())
                        .itemId(candidate.getItemId())
                        .warehouseId(candidate.getWarehouseId())
                        .locationId(normalizeLocation(candidate.getLocationId()))
                        .unit(request.getUnit())
                        .build())
                .toList();
        return getAvailabilities(context, exactRequests);
    }

    @Transactional(readOnly = true)
    public List<TransferSourceAvailabilityResponse> getAvailabilities(
            RequestContext context,
            List<TransferSourceAvailabilityRequest> requests
    ) {
        if (context == null || requests == null || requests.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        if (requests.size() > MAX_BATCH_SIZE || requests.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        // Batch được UI gọi ngay từ lúc mới chọn item/site. Dòng chưa có kho/vị
        // trí được bung qua source-options; dòng đủ nguồn dùng snapshot exact.
        Map<SourceKey, TransferSourceAvailabilityResponse> snapshots = new LinkedHashMap<>();
        List<TransferSourceAvailabilityResponse> responses = new java.util.ArrayList<>();
        for (TransferSourceAvailabilityRequest request : requests) {
            if (!hasStorageReference(request)) {
                responses.addAll(getSourceOptions(context, toOptionsRequest(request)));
            } else {
                    SourceKey key = SourceKey.of(request);
                    TransferSourceAvailabilityResponse snapshot = snapshots.computeIfAbsent(
                            key,
                            ignored -> getAvailability(context, request));
                responses.add(snapshot.toBuilder().checkId(request.getCheckId()).build());
            }
        }
        return List.copyOf(responses);
    }

    @Transactional(readOnly = true)
    public TransferSourceAvailabilityResponse getAvailability(
            RequestContext context,
            TransferSourceAvailabilityRequest request
    ) {
        if (context == null || request == null
                || !hasReference(request.getItemCode(), request.getItemId())
                || (!hasReference(request.getWarehouseCode(), request.getWarehouseId())
                    && !hasReference(request.getLocationCode(), request.getLocationId()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        Long companyId = context.getCompanyId();
        Item item = resolveItem(companyId, request.getItemCode(), request.getItemId(), true);
        ItemDTO cachedItem = itemExchangeService.getItemWithExchanges(context, item.getId())
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.item_not_found_or_inactive));
        // Thuộc tính item lấy từ database local là nguồn chuẩn của giao dịch;
        // cache chỉ cung cấp danh sách quy đổi để tránh dùng nhầm unit/pricing cũ.
        ItemDTO itemDTO = item.fromExchangeDTO(cachedItem.getExchanges() == null
                ? List.of() : cachedItem.getExchanges());

        WarehouseLocation requestedLocation = resolveLocationReference(
                companyId, request.getLocationCode(), request.getLocationId(), false);
        Warehouse warehouse = resolveWarehouse(
                companyId, request.getWarehouseCode(), request.getWarehouseId(), false);
        if (requestedLocation != null) {
            Warehouse locationWarehouse = resolveWarehouse(
                    companyId, null, requestedLocation.getWarehouseId(), true);
            if (warehouse != null && !Objects.equals(warehouse.getId(), locationWarehouse.getId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
            warehouse = locationWarehouse;
        }
        if (warehouse == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        final Warehouse resolvedWarehouse = warehouse;
        Site site = resolveSite(companyId, request.getSiteCode(), request.getSiteId(), false);
        Site warehouseSite = resolveSite(companyId, null, resolvedWarehouse.getSiteId(), true);
        if (site != null && !Objects.equals(site.getId(), warehouseSite.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_not_equals_site_id);
        }
        site = warehouseSite;
        WarehouseLocation location = resolveLocation(site, resolvedWarehouse, requestedLocation);

        String baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
        String selectedUnit = ObjectUtils.isEmpty(request.getUnit())
                ? baseUnit : CodeValidator.validateAndNormalizeUnit(request.getUnit());
        if (TransferV2TransactionBusiness.convertToBase(itemDTO, selectedUnit, BigDecimal.ONE) == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.transaction_validate_not_found_unit);
        }

        List<LotMaster> lots = lotMasterRepo.findAvailableLotsForTransferV2(
                companyId, item.getId(), baseUnit, site.getId(), warehouse.getId(),
                location == null ? null : location.getId(), ApplicationConstants.STATUS_ACTIVE);
        lots = TransferV2TransactionBusiness.sort(lots, item.getPricingMethod());

        Set<Long> lotIds = lots.stream().map(LotMaster::getId).collect(Collectors.toSet());
        Map<Long, BigDecimal> pendingByLot = lotIds.isEmpty()
                ? Map.of()
                : lotTransactionRepo.sumPendingQuantities(
                        companyId, lotIds,
                        request.getInvHeaderId() == null ? 0L : request.getInvHeaderId())
                .stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> nonNegative((BigDecimal) row[1]),
                        BigDecimal::add));
        List<LotSnapshot> allLotSnapshots = lots.stream()
                .map(lot -> snapshot(lot, pendingByLot.get(lot.getId())))
                .toList();
        List<LotSnapshot> lotSnapshots = allLotSnapshots.stream()
                .filter(snapshot -> snapshot.available().compareTo(BigDecimal.ZERO) > 0)
                .toList();

        BigDecimal lotAvailableBeforePendingBase = lots.stream()
                .map(this::availableOf)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal pendingTransferBase = allLotSnapshots.stream()
                .map(LotSnapshot::pending)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal lotAvailableBase = lotSnapshots.stream()
                .map(LotSnapshot::available)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        TransferWarehouseBalanceResponse warehouseBalance = itemWarehouseRepo.getBalanceForTransfer(
                companyId, item.getId(), site.getId(), warehouse.getId(),
                location == null ? null : location.getId(), baseUnit,
                ApplicationConstants.STATUS_ACTIVE);
        BigDecimal warehouseOnHandBase = nonNegative(
                warehouseBalance == null ? null : warehouseBalance.getOnHand());
        BigDecimal warehouseAllocatedBase = nonNegative(
                warehouseBalance == null ? null : warehouseBalance.getAllocated());
        BigDecimal warehouseAllocatedSoBase = nonNegative(
                warehouseBalance == null ? null : warehouseBalance.getAllocatedSo());
        BigDecimal warehouseAllocatedGiBase = nonNegative(
                warehouseBalance == null ? null : warehouseBalance.getAllocatedGi());
        BigDecimal warehouseAvailableBase = nonNegative(
                warehouseBalance == null ? null : warehouseBalance.getAvailable());
        // allocated là số ghi nhận; held là số thực suy ra từ invariant
        // available = onHand - allocated, giúp UI nhận biết dữ liệu đang lệch.
        BigDecimal warehouseHeldBase = warehouseOnHandBase
                .subtract(warehouseAvailableBase).max(BigDecimal.ZERO);
        BigDecimal warehouseAvailableAfterPendingBase = warehouseAvailableBase
                .subtract(pendingTransferBase).max(BigDecimal.ZERO);
        BigDecimal transferableAvailableBase = lotAvailableBase.min(warehouseAvailableAfterPendingBase);

        List<String> units = availableUnits(itemDTO, baseUnit);
        Map<String, BigDecimal> lotByUnit = convertFromBase(itemDTO, units, lotAvailableBase);
        Map<String, BigDecimal> warehouseByUnit = convertFromBase(itemDTO, units, warehouseAvailableBase);
        Map<String, BigDecimal> warehouseOnHandByUnit = convertFromBase(
                itemDTO, units, warehouseOnHandBase);
        Map<String, BigDecimal> warehouseAllocatedByUnit = convertFromBase(
                itemDTO, units, warehouseAllocatedBase);
        Map<String, BigDecimal> warehouseAllocatedSoByUnit = convertFromBase(
                itemDTO, units, warehouseAllocatedSoBase);
        Map<String, BigDecimal> warehouseAllocatedGiByUnit = convertFromBase(
                itemDTO, units, warehouseAllocatedGiBase);
        Map<String, BigDecimal> warehouseHeldByUnit = convertFromBase(
                itemDTO, units, warehouseHeldBase);
        Map<String, BigDecimal> warehouseAvailableAfterPendingByUnit = convertFromBase(
                itemDTO, units, warehouseAvailableAfterPendingBase);
        Map<String, BigDecimal> transferableByUnit = convertFromBase(
                itemDTO, units, transferableAvailableBase);
        List<TransferLotAvailabilityResponse> lotResponses = lotSnapshots.stream()
                .map(snapshot -> lotResponse(itemDTO, units, baseUnit, selectedUnit, snapshot))
                .toList();

        String pricingMethod = ApplicationConstants.PricingMethod.canonicalValue(item.getPricingMethod());
        boolean lotManaged = Boolean.TRUE.equals(item.getLotManaged());
        return TransferSourceAvailabilityResponse.builder()
                .checkId(request.getCheckId())
                .itemId(item.getId())
                .itemCode(item.getCode())
                .itemName(item.getName())
                .lotManaged(lotManaged)
                .lotSelectionRequired(TransferV2TransactionBusiness.requiresSpecificLot(
                        lotManaged, pricingMethod))
                .pricingMethod(pricingMethod)
                .siteId(site.getId())
                .siteCode(site.getCode())
                .warehouseId(warehouse.getId())
                .warehouseCode(warehouse.getCode())
                .locationId(location == null ? null : location.getId())
                .locationCode(location == null ? null : location.getCode())
                .baseUnit(baseUnit)
                .selectedUnit(selectedUnit)
                .units(units)
                .lotCount(lotResponses.size())
                .lotAvailableBase(lotAvailableBase)
                .lotAvailableBeforePendingBase(lotAvailableBeforePendingBase)
                .pendingTransferBase(pendingTransferBase)
                .warehouseAvailableBase(warehouseAvailableBase)
                .warehouseOnHandBase(warehouseOnHandBase)
                .warehouseAllocatedBase(warehouseAllocatedBase)
                .warehouseAllocatedSoBase(warehouseAllocatedSoBase)
                .warehouseAllocatedGiBase(warehouseAllocatedGiBase)
                .warehouseHeldBase(warehouseHeldBase)
                .warehouseAvailableAfterPendingBase(warehouseAvailableAfterPendingBase)
                .transferableAvailableBase(transferableAvailableBase)
                .lotAvailable(lotByUnit.get(selectedUnit))
                .warehouseAvailable(warehouseByUnit.get(selectedUnit))
                .warehouseOnHand(warehouseOnHandByUnit.get(selectedUnit))
                .warehouseAllocated(warehouseAllocatedByUnit.get(selectedUnit))
                .warehouseAllocatedSo(warehouseAllocatedSoByUnit.get(selectedUnit))
                .warehouseAllocatedGi(warehouseAllocatedGiByUnit.get(selectedUnit))
                .warehouseHeld(warehouseHeldByUnit.get(selectedUnit))
                .warehouseAvailableAfterPending(warehouseAvailableAfterPendingByUnit.get(selectedUnit))
                .transferableAvailable(transferableByUnit.get(selectedUnit))
                .lotAvailableByUnit(lotByUnit)
                .warehouseAvailableByUnit(warehouseByUnit)
                .warehouseOnHandByUnit(warehouseOnHandByUnit)
                .warehouseAllocatedByUnit(warehouseAllocatedByUnit)
                .warehouseAllocatedSoByUnit(warehouseAllocatedSoByUnit)
                .warehouseAllocatedGiByUnit(warehouseAllocatedGiByUnit)
                .warehouseHeldByUnit(warehouseHeldByUnit)
                .warehouseAvailableAfterPendingByUnit(warehouseAvailableAfterPendingByUnit)
                .transferableAvailableByUnit(transferableByUnit)
                .lots(lotResponses)
                .build();
    }

    private WarehouseLocation resolveLocation(
            Site site,
            Warehouse warehouse,
            WarehouseLocation location
    ) {
        boolean siteUsesLocation = Boolean.TRUE.equals(site.getIsLocation());
        if (!siteUsesLocation) {
            if (location != null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
            }
            return null;
        }
        if (location == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required);
        }
        if (!Objects.equals(location.getWarehouseId(), warehouse.getId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        if (!Boolean.TRUE.equals(location.getIsLeaf())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
        }
        String maxLocationType = warehouse.getMaxLocationType();
        if (ObjectUtils.isNotEmpty(maxLocationType)
                && !ApplicationConstants.WarehouseType.fromValue(maxLocationType)
                .allowType(ApplicationConstants.WarehouseType.fromValue(location.getType()))) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_site_used,
                    maxLocationType);
        }
        return location;
    }

    private TransferLotAvailabilityResponse lotResponse(
            ItemDTO item,
            List<String> units,
            String baseUnit,
            String selectedUnit,
            LotSnapshot snapshot
    ) {
        LotMaster lot = snapshot.lot();
        BigDecimal baseAvailable = snapshot.available();
        Map<String, BigDecimal> byUnit = convertFromBase(item, units, baseAvailable);
        return TransferLotAvailabilityResponse.builder()
                .lotId(lot.getId())
                .lotCode(lot.getCode())
                .receiverDate(lot.getReceiverDate())
                .expiredDate(lot.getExpiredDate())
                .baseUnit(baseUnit)
                .selectedUnit(selectedUnit)
                .baseAvailable(baseAvailable)
                .availableBeforePendingBase(snapshot.availableBeforePending())
                .pendingTransferBase(snapshot.pending())
                .available(byUnit.get(selectedUnit))
                .availableByUnit(byUnit)
                .build();
    }

    private List<String> availableUnits(ItemDTO item, String baseUnit) {
        Set<String> candidates = new LinkedHashSet<>();
        candidates.add(baseUnit);
        for (ItemExchangeDTO exchange : item.getExchanges() == null ? List.<ItemExchangeDTO>of() : item.getExchanges()) {
            if (exchange == null || Objects.equals(exchange.getStatus(), ApplicationConstants.STATUS_INACTIVE)
                    || exchange.getRate() == null || exchange.getRate().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            if (ObjectUtils.isNotEmpty(exchange.getFromUnit())) {
                candidates.add(CodeValidator.normalizeUnit(exchange.getFromUnit()));
            }
            if (ObjectUtils.isNotEmpty(exchange.getToUnit())) {
                candidates.add(CodeValidator.normalizeUnit(exchange.getToUnit()));
            }
        }
        return candidates.stream()
                .filter(unit -> TransferV2TransactionBusiness.convertToBase(item, unit, BigDecimal.ONE) != null)
                .toList();
    }

    private Map<String, BigDecimal> convertFromBase(
            ItemDTO item,
            List<String> units,
            BigDecimal baseQuantity
    ) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        for (String unit : units) {
            TransferV2TransactionBusiness.UnitConversion conversion =
                    TransferV2TransactionBusiness.convertToBase(item, unit, BigDecimal.ONE);
            if (conversion != null) {
                result.put(unit, baseQuantity.divide(
                        conversion.baseQuantity(), MathContext.DECIMAL128));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private Item resolveItem(
            Long companyId,
            String itemCode,
            Long itemId,
            boolean required
    ) {
        Item byCode = ObjectUtils.isEmpty(itemCode) ? null
                : itemRepo.findByCompanyIdAndCode(companyId, normalizeCode(itemCode)).orElse(null);
        Item byId = itemId == null ? null
                : itemRepo.findByCompanyIdAndId(companyId, itemId).orElse(null);
        if (ObjectUtils.isNotEmpty(itemCode) && byCode == null
                || itemId != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
        }
        Item item = byCode != null ? byCode : byId;
        if (item == null) {
            if (required) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            }
            return null;
        }
        if (!isActiveStockItem(item)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
        }
        return item;
    }

    private Warehouse resolveWarehouse(
            Long companyId,
            String warehouseCode,
            Long warehouseId,
            boolean required
    ) {
        Warehouse byCode = ObjectUtils.isEmpty(warehouseCode) ? null
                : warehouseRepo.findByCompanyIdAndCode(
                        companyId, normalizeCode(warehouseCode)).orElse(null);
        Warehouse byId = warehouseId == null ? null
                : warehouseRepo.findByCompanyIdAndId(companyId, warehouseId).orElse(null);
        if (ObjectUtils.isNotEmpty(warehouseCode) && byCode == null
                || warehouseId != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found_detail,
                    ObjectUtils.isNotEmpty(warehouseCode) ? warehouseCode : warehouseId);
        }
        Warehouse warehouse = byCode != null ? byCode : byId;
        if (warehouse == null) {
            if (required) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_validate_not_found);
            }
            return null;
        }
        if (!isActive(warehouse)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found_detail,
                    warehouse.getCode());
        }
        return warehouse;
    }

    private Site resolveSite(
            Long companyId,
            String siteCode,
            Long siteId,
            boolean required
    ) {
        Site byCode = ObjectUtils.isEmpty(siteCode) ? null
                : siteRepo.findByCompanyIdAndCode(
                        companyId, normalizeCode(siteCode)).orElse(null);
        Site byId = siteId == null ? null
                : siteRepo.findByCompanyIdAndId(companyId, siteId).orElse(null);
        if (ObjectUtils.isNotEmpty(siteCode) && byCode == null
                || siteId != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_not_found_site_detail,
                    ObjectUtils.isNotEmpty(siteCode) ? siteCode : siteId);
        }
        Site site = byCode != null ? byCode : byId;
        if (site == null) {
            if (required) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.inv_header_validate_not_found_site);
            }
            return null;
        }
        if (!isActive(site)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_not_found_site_detail,
                    site.getCode());
        }
        return site;
    }

    private WarehouseLocation resolveLocationReference(
            Long companyId,
            String locationCode,
            Long locationId,
            boolean required
    ) {
        WarehouseLocation byCode = ObjectUtils.isEmpty(locationCode) ? null
                : warehouseLocationRepo.findByCompanyIdAndCode(
                        companyId, normalizeCode(locationCode)).orElse(null);
        WarehouseLocation byId = normalizeLocation(locationId) == null ? null
                : warehouseLocationRepo.findByCompanyIdAndId(
                        companyId, normalizeLocation(locationId)).orElse(null);
        if (ObjectUtils.isNotEmpty(locationCode) && byCode == null
                || normalizeLocation(locationId) != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
        }
        WarehouseLocation location = byCode != null ? byCode : byId;
        if (location == null) {
            if (required) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
            }
            return null;
        }
        if (!isActive(location)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
        }
        return location;
    }

    private static boolean hasReference(String code, Long id) {
        return ObjectUtils.isNotEmpty(code) || id != null && id != 0L;
    }

    private static boolean hasStorageReference(TransferSourceAvailabilityRequest request) {
        return request != null
                && (hasReference(request.getWarehouseCode(), request.getWarehouseId())
                    || hasReference(request.getLocationCode(), request.getLocationId()));
    }

    private static TransferSourceOptionsRequest toOptionsRequest(
            TransferSourceAvailabilityRequest request
    ) {
        return TransferSourceOptionsRequest.builder()
                .checkId(request.getCheckId())
                .invHeaderId(request.getInvHeaderId())
                .itemId(request.getItemId())
                .itemCode(request.getItemCode())
                .siteId(request.getSiteId())
                .siteCode(request.getSiteCode())
                .warehouseId(request.getWarehouseId())
                .warehouseCode(request.getWarehouseCode())
                .locationId(request.getLocationId())
                .locationCode(request.getLocationCode())
                .unit(request.getUnit())
                .limit(MAX_BATCH_SIZE)
                .build();
    }

    private static String normalizeCode(String code) {
        return code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    }

    private boolean isActiveStockItem(Item item) {
        return isActive(item) && Boolean.TRUE.equals(item.getStock());
    }

    private boolean isActive(com.xdp.lib.models.PersistableEntity<?> entity) {
        return Objects.equals(entity.getStatus(), ApplicationConstants.STATUS_ACTIVE);
    }

    private BigDecimal availableOf(LotMaster lot) {
        return nonNegative(lot == null ? null : lot.getAvailable());
    }

    private BigDecimal nonNegative(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value.max(BigDecimal.ZERO);
    }

    private static Long normalizeLocation(Long locationId) {
        return locationId == null || locationId == 0L ? null : locationId;
    }

    private LotSnapshot snapshot(LotMaster lot, BigDecimal pending) {
        BigDecimal physicalAvailable = availableOf(lot);
        BigDecimal normalizedPending = nonNegative(pending);
        return new LotSnapshot(
                lot,
                physicalAvailable,
                normalizedPending,
                physicalAvailable.subtract(normalizedPending).max(BigDecimal.ZERO));
    }

    private record LotSnapshot(
            LotMaster lot,
            BigDecimal availableBeforePending,
            BigDecimal pending,
            BigDecimal available
    ) {}

    private record SourceKey(
            Long invHeaderId,
            Long itemId,
            String itemCode,
            Long siteId,
            String siteCode,
            Long warehouseId,
            String warehouseCode,
            Long locationId,
            String locationCode,
            String unit
    ) {
        private static SourceKey of(TransferSourceAvailabilityRequest request) {
            String normalizedUnit = request == null || request.getUnit() == null
                    ? null : request.getUnit().trim().toUpperCase(Locale.ROOT);
            return request == null
                    ? new SourceKey(null, null, null, null, null, null, null, null, null, null)
                    : new SourceKey(
                            request.getInvHeaderId(), request.getItemId(), normalizeCode(request.getItemCode()),
                            request.getSiteId(), normalizeCode(request.getSiteCode()),
                            request.getWarehouseId(), normalizeCode(request.getWarehouseCode()),
                            TransferSourceAvailabilityService.normalizeLocation(request.getLocationId()),
                            normalizeCode(request.getLocationCode()), normalizedUnit);
        }
    }
}
