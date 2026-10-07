package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.request.TransferSourceAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceBulkAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceOptionsRequest;
import com.xdp.inv.dto.response.TransferLotAvailabilityResponse;
import com.xdp.inv.dto.response.TransferSourceBulkAvailabilityResponse;
import com.xdp.inv.dto.response.TransferSourceBulkRowResponse;
import com.xdp.inv.dto.response.TransferSourceCandidateResponse;
import com.xdp.inv.dto.response.TransferSourceAvailabilityResponse;
import com.xdp.inv.dto.response.TransferWarehouseBalanceResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemWarehouse;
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
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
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
import java.time.Instant;
import java.math.MathContext;
import java.util.Collections;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
    static final int MAX_BULK_SIZE = 10_000;
    static final int BULK_QUERY_CHUNK_SIZE = 500;
    static final int REFERENCE_QUERY_CHUNK_SIZE = 1_000;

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
                        context.getRequester(),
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
        return exactRequests.stream().map(row -> getAvailability(context, row, true)).toList();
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

    /**
     * Entry point linh hoạt cho UI chọn nguồn từng bước.
     *
     * <p>Khi đã có kho/vị trí, response là một snapshot nguồn chính xác như
     * contract cũ. Khi mới có item/site, response là danh sách các nguồn phù
     * hợp. Nhờ vậy UI không cần đổi URL giữa lúc chọn item và lúc chọn đủ
     * nguồn, đồng thời các caller exact hiện tại không bị đổi response.</p>
     */
    @Transactional(readOnly = true)
    public Object getAvailabilityForUi(
            RequestContext context,
            TransferSourceAvailabilityRequest request
    ) {
        if (context == null || request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        return hasStorageReference(request)
                ? getAvailability(context, request)
                : getSourceOptions(context, toOptionsRequest(request));
    }

    /**
     * Tra summary tồn cho tối đa 10.000 dòng TRANSFER.
     *
     * <p>Khác endpoint chi tiết, luồng này resolve toàn bộ tham chiếu một lần,
     * gom các dòng trùng nguồn rồi đọc item_warehouse, lot_master và pending
     * theo chunk. Không trả danh sách lot để response không phình theo số dòng;
     * UI chỉ gọi endpoint chi tiết khi người dùng mở một dòng.</p>
     */
    @Transactional(readOnly = true)
    public TransferSourceBulkAvailabilityResponse getBulkAvailabilities(
            RequestContext context,
            TransferSourceBulkAvailabilityRequest bulkRequest
    ) {
        if (context == null || bulkRequest == null
                || bulkRequest.getRows() == null || bulkRequest.getRows().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        List<TransferSourceAvailabilityRequest> requests = bulkRequest.getRows();
        if (requests.size() > MAX_BULK_SIZE) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }

        Long excludeHeaderId = resolveBulkHeaderId(bulkRequest);
        BulkReferences references = loadBulkReferences(context, requests);
        TransferSourceBulkRowResponse[] output = new TransferSourceBulkRowResponse[requests.size()];
        List<ResolvedBulkRow> resolvedRows = new ArrayList<>();

        for (int index = 0; index < requests.size(); index++) {
            TransferSourceAvailabilityRequest request = requests.get(index);
            try {
                resolvedRows.add(resolveBulkRow(index, request, references));
            } catch (BulkRowException error) {
                output[index] = invalidBulkRow(index, request, error);
            }
        }

        LinkedHashSet<StorageKey> uniqueSources = resolvedRows.stream()
                .map(ResolvedBulkRow::storageKey)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<StorageKey, BaseAvailabilitySnapshot> snapshots = loadBulkSnapshots(
                context.getCompanyId(), uniqueSources, references, excludeHeaderId);

        for (ResolvedBulkRow row : resolvedRows) {
            BaseAvailabilitySnapshot snapshot = snapshots.getOrDefault(
                    row.storageKey(), BaseAvailabilitySnapshot.empty());
            output[row.rowIndex()] = validBulkRow(row, snapshot);
        }

        List<TransferSourceBulkRowResponse> rows = List.of(output);
        int validRows = resolvedRows.size();
        return TransferSourceBulkAvailabilityResponse.builder()
                .totalRows(requests.size())
                .uniqueSourceCount(uniqueSources.size())
                .validRows(validRows)
                .invalidRows(requests.size() - validRows)
                .rows(rows)
                .build();
    }

    @Transactional(readOnly = true)
    public TransferSourceAvailabilityResponse getAvailability(
            RequestContext context,
            TransferSourceAvailabilityRequest request
    ) {
        return getAvailability(context, request, false);
    }

    private TransferSourceAvailabilityResponse getAvailability(
            RequestContext context, TransferSourceAvailabilityRequest request, boolean filterReadPermission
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
        Instant businessTime = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
        lots = lots.stream()
                .filter(lot -> LotService.isNotExpired(lot.getExpiredDate(), businessTime))
                .toList();
        lots = TransferV2TransactionBusiness.sort(lots, item.getPricingMethod());
        Set<Long> sourceLotIds = lots.stream().map(LotMaster::getId).collect(Collectors.toSet());

        // Filter before totals/pending and response mapping: hidden lots must not
        // leak through either the list or its aggregated availability.
        if (filterReadPermission && !lots.isEmpty()) {
            Set<Long> readableIds = lotMasterRepo.findReadableTransferLotIds(
                    companyId, context.getRequester(),
                    lots.stream().map(LotMaster::getId).collect(Collectors.toSet()));
            lots = lots.stream().filter(lot -> readableIds.contains(lot.getId())).toList();
        }

        Map<Long, BigDecimal> pendingByLot = sourceLotIds.isEmpty()
                ? Map.of()
                : lotTransactionRepo.sumPendingQuantities(
                        companyId, sourceLotIds,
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
                // Kho van bi rang buoc boi pending cua ca lo an; quyen doc
                // khong duoc lam tang luong co the dieu chuyen cua bucket.
                .subtract(pendingByLot.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                .max(BigDecimal.ZERO);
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
                .siteName(site.getName())
                .warehouseId(warehouse.getId())
                .warehouseCode(warehouse.getCode())
                .warehouseName(warehouse.getName())
                .locationId(location == null ? null : location.getId())
                .locationCode(location == null ? null : location.getCode())
                .locationName(location == null ? null : location.getName())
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

    private Long resolveBulkHeaderId(TransferSourceBulkAvailabilityRequest request) {
        Set<Long> headerIds = request.getRows().stream()
                .filter(Objects::nonNull)
                .map(TransferSourceAvailabilityRequest::getInvHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (request.getInvHeaderId() != null) {
            headerIds.add(request.getInvHeaderId());
        }
        if (headerIds.size() > 1) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        return headerIds.isEmpty() ? 0L : headerIds.iterator().next();
    }

    private BulkReferences loadBulkReferences(
            RequestContext context,
            List<TransferSourceAvailabilityRequest> requests
    ) {
        Long companyId = context.getCompanyId();
        Set<Long> itemIds = new LinkedHashSet<>();
        Set<String> itemCodes = new LinkedHashSet<>();
        Set<Long> siteIds = new LinkedHashSet<>();
        Set<String> siteCodes = new LinkedHashSet<>();
        Set<Long> warehouseIds = new LinkedHashSet<>();
        Set<String> warehouseCodes = new LinkedHashSet<>();
        Set<Long> locationIds = new LinkedHashSet<>();
        Set<String> locationCodes = new LinkedHashSet<>();

        for (TransferSourceAvailabilityRequest request : requests) {
            if (request == null) continue;
            addId(itemIds, request.getItemId());
            addCode(itemCodes, request.getItemCode());
            addId(siteIds, request.getSiteId());
            addCode(siteCodes, request.getSiteCode());
            addId(warehouseIds, request.getWarehouseId());
            addCode(warehouseCodes, request.getWarehouseCode());
            addId(locationIds, normalizeLocation(request.getLocationId()));
            addCode(locationCodes, request.getLocationCode());
        }

        List<Item> items = new ArrayList<>();
        for (Set<Long> chunk : chunks(itemIds, REFERENCE_QUERY_CHUNK_SIZE)) {
            items.addAll(itemRepo.findAllByCompanyIdAndIdIn(companyId, chunk));
        }
        for (Set<String> chunk : chunks(itemCodes, REFERENCE_QUERY_CHUNK_SIZE)) {
            items.addAll(itemRepo.findAllByCompanyIdAndCodeIn(companyId, chunk));
        }
        Map<Long, Item> itemsById = uniqueById(items, Item::getId);
        Map<String, Item> itemsByCode = uniqueByCode(items, Item::getCode);

        List<WarehouseLocation> locations = new ArrayList<>();
        for (Set<Long> chunk : chunks(locationIds, REFERENCE_QUERY_CHUNK_SIZE)) {
            locations.addAll(warehouseLocationRepo.findAllByCompanyIdAndIdIn(companyId, chunk));
        }
        for (Set<String> chunk : chunks(locationCodes, REFERENCE_QUERY_CHUNK_SIZE)) {
            locations.addAll(warehouseLocationRepo.findAllByCompanyIdAndCodeIn(companyId, chunk));
        }
        locations.forEach(location -> addId(warehouseIds, location.getWarehouseId()));

        List<Warehouse> warehouses = new ArrayList<>();
        for (Set<Long> chunk : chunks(warehouseIds, REFERENCE_QUERY_CHUNK_SIZE)) {
            warehouses.addAll(warehouseRepo.findAllByCompanyIdAndIdIn(companyId, chunk));
        }
        for (Set<String> chunk : chunks(warehouseCodes, REFERENCE_QUERY_CHUNK_SIZE)) {
            try (Stream<Warehouse> stream = warehouseRepo.findByCompanyIdAndCodeIn(companyId, chunk)) {
                warehouses.addAll(stream.toList());
            }
        }
        warehouses.forEach(warehouse -> addId(siteIds, warehouse.getSiteId()));

        List<Site> sites = new ArrayList<>();
        for (Set<Long> chunk : chunks(siteIds, REFERENCE_QUERY_CHUNK_SIZE)) {
            sites.addAll(siteRepo.findAllByCompanyIdAndIdIn(companyId, chunk));
        }
        for (Set<String> chunk : chunks(siteCodes, REFERENCE_QUERY_CHUNK_SIZE)) {
            try (Stream<Site> stream = siteRepo.findByCompanyIdAndCodeIn(companyId, chunk)) {
                sites.addAll(stream.toList());
            }
        }

        Map<Long, List<ItemExchangeDTO>> exchangesByItem = new HashMap<>();
        for (Set<Long> chunk : chunks(itemsById.keySet(), REFERENCE_QUERY_CHUNK_SIZE)) {
            itemExchangeService.findMapByItemIds(context, chunk).forEach((itemId, exchanges) ->
                    exchangesByItem.computeIfAbsent(itemId, ignored -> new ArrayList<>())
                            .addAll(exchanges));
        }
        Map<Long, ItemDTO> itemDtos = itemsById.values().stream().collect(Collectors.toMap(
                Item::getId,
                item -> item.fromExchangeDTO(exchangesByItem.getOrDefault(item.getId(), List.of())),
                (left, right) -> left,
                LinkedHashMap::new));

        return new BulkReferences(
                itemsById, itemsByCode, itemDtos,
                uniqueById(sites, Site::getId), uniqueByCode(sites, Site::getCode),
                uniqueById(warehouses, Warehouse::getId), uniqueByCode(warehouses, Warehouse::getCode),
                uniqueById(locations, WarehouseLocation::getId),
                uniqueByCode(locations, WarehouseLocation::getCode));
    }

    private ResolvedBulkRow resolveBulkRow(
            int rowIndex,
            TransferSourceAvailabilityRequest request,
            BulkReferences references
    ) {
        if (request == null) {
            throw rowError("request", ApplicationConstants.ValidationCode.request_required);
        }

        Item item = resolveBulkItem(request, references);
        WarehouseLocation requestedLocation = resolveBulkLocation(request, references);
        Warehouse warehouse = resolveBulkWarehouse(request, references);
        if (requestedLocation != null) {
            Warehouse locationWarehouse = references.warehousesById().get(requestedLocation.getWarehouseId());
            if (locationWarehouse == null || !isActive(locationWarehouse)) {
                throw rowError("warehouse",
                        ApplicationConstants.ValidationCode.warehouse_validate_not_found_detail,
                        requestedLocation.getWarehouseId());
            }
            if (warehouse != null && !Objects.equals(warehouse.getId(), locationWarehouse.getId())) {
                throw rowError("location", ApplicationConstants.ValidationCode.invalid_request);
            }
            warehouse = locationWarehouse;
        }
        if (warehouse == null) {
            throw rowError("warehouse", ApplicationConstants.ValidationCode.request_required);
        }

        Site requestedSite = resolveBulkSite(request, references);
        Site site = references.sitesById().get(warehouse.getSiteId());
        if (site == null || !isActive(site)) {
            throw rowError("site",
                    ApplicationConstants.ValidationCode.inv_header_validate_not_found_site_detail,
                    warehouse.getSiteId());
        }
        if (requestedSite != null && !Objects.equals(requestedSite.getId(), site.getId())) {
            throw rowError("warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_equals_site_id);
        }

        WarehouseLocation location = resolveBulkStorageLocation(
                site, warehouse, requestedLocation);
        String baseUnit;
        String selectedUnit;
        try {
            baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
            selectedUnit = ObjectUtils.isEmpty(request.getUnit())
                    ? baseUnit : CodeValidator.validateAndNormalizeUnit(request.getUnit());
        } catch (Exception ignored) {
            throw rowError("unit",
                    ApplicationConstants.ValidationCode.transaction_validate_not_found_unit);
        }
        ItemDTO itemDTO = references.itemDtos().get(item.getId());
        if (itemDTO == null || TransferV2TransactionBusiness.convertToBase(
                itemDTO, selectedUnit, BigDecimal.ONE) == null) {
            throw rowError("unit",
                    ApplicationConstants.ValidationCode.transaction_validate_not_found_unit);
        }

        return new ResolvedBulkRow(
                rowIndex, request, item, itemDTO, site, warehouse, location,
                baseUnit, selectedUnit,
                new StorageKey(item.getId(), site.getId(), warehouse.getId(),
                        location == null ? null : location.getId()));
    }

    private Item resolveBulkItem(
            TransferSourceAvailabilityRequest request,
            BulkReferences references
    ) {
        Item byCode = ObjectUtils.isEmpty(request.getItemCode()) ? null
                : references.itemsByCode().get(normalizeCode(request.getItemCode()));
        Item byId = request.getItemId() == null ? null
                : references.itemsById().get(request.getItemId());
        if (!hasReference(request.getItemCode(), request.getItemId())
                || ObjectUtils.isNotEmpty(request.getItemCode()) && byCode == null
                || request.getItemId() != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw rowError("item", ApplicationConstants.ValidationCode.item_validate_not_found_id);
        }
        Item item = byCode != null ? byCode : byId;
        if (!isActiveStockItem(item)) {
            throw rowError("item", ApplicationConstants.ValidationCode.item_validate_not_found_id);
        }
        return item;
    }

    private Warehouse resolveBulkWarehouse(
            TransferSourceAvailabilityRequest request,
            BulkReferences references
    ) {
        Warehouse byCode = ObjectUtils.isEmpty(request.getWarehouseCode()) ? null
                : references.warehousesByCode().get(normalizeCode(request.getWarehouseCode()));
        Warehouse byId = request.getWarehouseId() == null ? null
                : references.warehousesById().get(request.getWarehouseId());
        if (ObjectUtils.isNotEmpty(request.getWarehouseCode()) && byCode == null
                || request.getWarehouseId() != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            Object reference = ObjectUtils.isNotEmpty(request.getWarehouseCode())
                    ? request.getWarehouseCode() : request.getWarehouseId();
            throw rowError("warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found_detail,
                    reference);
        }
        Warehouse warehouse = byCode != null ? byCode : byId;
        if (warehouse != null && !isActive(warehouse)) {
            throw rowError("warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found_detail,
                    warehouse.getCode());
        }
        return warehouse;
    }

    private Site resolveBulkSite(
            TransferSourceAvailabilityRequest request,
            BulkReferences references
    ) {
        Site byCode = ObjectUtils.isEmpty(request.getSiteCode()) ? null
                : references.sitesByCode().get(normalizeCode(request.getSiteCode()));
        Site byId = request.getSiteId() == null ? null
                : references.sitesById().get(request.getSiteId());
        if (ObjectUtils.isNotEmpty(request.getSiteCode()) && byCode == null
                || request.getSiteId() != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            Object reference = ObjectUtils.isNotEmpty(request.getSiteCode())
                    ? request.getSiteCode() : request.getSiteId();
            throw rowError("site",
                    ApplicationConstants.ValidationCode.inv_header_validate_not_found_site_detail,
                    reference);
        }
        Site site = byCode != null ? byCode : byId;
        if (site != null && !isActive(site)) {
            throw rowError("site",
                    ApplicationConstants.ValidationCode.inv_header_validate_not_found_site_detail,
                    site.getCode());
        }
        return site;
    }

    private WarehouseLocation resolveBulkLocation(
            TransferSourceAvailabilityRequest request,
            BulkReferences references
    ) {
        Long locationId = normalizeLocation(request.getLocationId());
        WarehouseLocation byCode = ObjectUtils.isEmpty(request.getLocationCode()) ? null
                : references.locationsByCode().get(normalizeCode(request.getLocationCode()));
        WarehouseLocation byId = locationId == null ? null
                : references.locationsById().get(locationId);
        if (ObjectUtils.isNotEmpty(request.getLocationCode()) && byCode == null
                || locationId != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw rowError("location",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
        }
        WarehouseLocation location = byCode != null ? byCode : byId;
        if (location != null && !isActive(location)) {
            throw rowError("location",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
        }
        return location;
    }

    private WarehouseLocation resolveBulkStorageLocation(
            Site site,
            Warehouse warehouse,
            WarehouseLocation location
    ) {
        if (!Boolean.TRUE.equals(site.getIsLocation())) {
            if (location != null) {
                throw rowError("location",
                        ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
            }
            return null;
        }
        if (location == null) {
            throw rowError("location",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required);
        }
        if (!Objects.equals(location.getWarehouseId(), warehouse.getId())) {
            throw rowError("location", ApplicationConstants.ValidationCode.invalid_request);
        }
        if (!Boolean.TRUE.equals(location.getIsLeaf())) {
            throw rowError("location",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
        }
        String maxLocationType = warehouse.getMaxLocationType();
        if (ObjectUtils.isNotEmpty(maxLocationType)
                && !ApplicationConstants.WarehouseType.fromValue(maxLocationType)
                .allowType(ApplicationConstants.WarehouseType.fromValue(location.getType()))) {
            throw rowError("location",
                    ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_site_used,
                    maxLocationType);
        }
        return location;
    }

    private Map<StorageKey, BaseAvailabilitySnapshot> loadBulkSnapshots(
            Long companyId,
            Set<StorageKey> sourceKeys,
            BulkReferences references,
            Long excludeHeaderId
    ) {
        Map<StorageKey, BaseAvailabilitySnapshot> snapshots = new HashMap<>();
        for (Set<StorageKey> chunk : chunks(sourceKeys, BULK_QUERY_CHUNK_SIZE)) {
            Set<Long> itemIds = chunk.stream().map(StorageKey::itemId).collect(Collectors.toSet());
            Set<Long> siteIds = chunk.stream().map(StorageKey::siteId).collect(Collectors.toSet());
            Set<Long> warehouseIds = chunk.stream().map(StorageKey::warehouseId).collect(Collectors.toSet());

            Map<StorageKey, WarehouseAccumulator> warehouseBySource = new HashMap<>();
            for (ItemWarehouse inventory : itemWarehouseRepo.findTransferBalancesBulk(
                    companyId, itemIds, siteIds, warehouseIds,
                    ApplicationConstants.STATUS_ACTIVE)) {
                StorageKey key = storageKeyOf(inventory, references);
                if (key == null || !chunk.contains(key) || !usesBaseUnit(
                        inventory.getItemId(), inventory.getUnit(), references)) {
                    continue;
                }
                warehouseBySource.computeIfAbsent(key, ignored -> new WarehouseAccumulator())
                        .add(inventory);
            }

            Map<StorageKey, List<LotMaster>> lotsBySource = new HashMap<>();
            for (LotMaster lot : lotMasterRepo.findTransferLotsBulk(
                    companyId, itemIds, siteIds, warehouseIds,
                    ApplicationConstants.STATUS_ACTIVE)) {
                StorageKey key = storageKeyOf(lot, references);
                if (key == null || !chunk.contains(key)
                        || !usesBaseUnit(lot.getItemId(), lot.getUnit(), references)) {
                    continue;
                }
                lotsBySource.computeIfAbsent(key, ignored -> new ArrayList<>()).add(lot);
            }

            Set<Long> lotIds = lotsBySource.values().stream().flatMap(List::stream)
                    .map(LotMaster::getId).collect(Collectors.toSet());
            Map<Long, BigDecimal> pendingByLot = new HashMap<>();
            for (Set<Long> lotIdChunk : chunks(lotIds, REFERENCE_QUERY_CHUNK_SIZE)) {
                lotTransactionRepo.sumPendingQuantities(
                                companyId, lotIdChunk, excludeHeaderId == null ? 0L : excludeHeaderId)
                        .forEach(row -> pendingByLot.merge(
                                (Long) row[0], nonNegative((BigDecimal) row[1]), BigDecimal::add));
            }

            for (StorageKey key : chunk) {
                WarehouseAccumulator warehouse = warehouseBySource.getOrDefault(
                        key, new WarehouseAccumulator());
                List<LotMaster> lots = lotsBySource.getOrDefault(key, List.of());
                BigDecimal lotBeforePending = BigDecimal.ZERO;
                BigDecimal pending = BigDecimal.ZERO;
                BigDecimal lotAvailable = BigDecimal.ZERO;
                int lotCount = 0;
                for (LotMaster lot : lots) {
                    BigDecimal physical = availableOf(lot);
                    BigDecimal lotPending = pendingByLot.getOrDefault(lot.getId(), BigDecimal.ZERO);
                    BigDecimal available = physical.subtract(lotPending).max(BigDecimal.ZERO);
                    lotBeforePending = lotBeforePending.add(physical);
                    pending = pending.add(lotPending);
                    lotAvailable = lotAvailable.add(available);
                    if (available.compareTo(BigDecimal.ZERO) > 0) lotCount++;
                }
                BigDecimal held = warehouse.onHand.subtract(warehouse.available)
                        .max(BigDecimal.ZERO);
                BigDecimal warehouseAfterPending = warehouse.available.subtract(pending)
                        .max(BigDecimal.ZERO);
                snapshots.put(key, new BaseAvailabilitySnapshot(
                        lotCount, lotBeforePending, pending, lotAvailable,
                        warehouse.onHand, warehouse.allocated, warehouse.allocatedSo,
                        warehouse.allocatedGi, held, warehouse.available,
                        warehouseAfterPending, lotAvailable.min(warehouseAfterPending)));
            }
        }
        return snapshots;
    }

    private StorageKey storageKeyOf(ItemWarehouse inventory, BulkReferences references) {
        Site site = references.sitesById().get(inventory.getSiteId());
        if (site == null) return null;
        Long inventoryLocationId = normalizeLocation(inventory.getLocationId());
        boolean siteUsesLocation = Boolean.TRUE.equals(site.getIsLocation());
        // Tồn cấp kho và tồn cấp vị trí là hai bucket độc lập. Không ép bản ghi
        // vị trí về key kho và cũng không dùng bản ghi kho cho một site vị trí.
        if (siteUsesLocation != (inventoryLocationId != null)) return null;
        Long locationId = siteUsesLocation ? inventoryLocationId : null;
        return new StorageKey(inventory.getItemId(), inventory.getSiteId(),
                inventory.getWarehouseId(), locationId);
    }

    private StorageKey storageKeyOf(LotMaster lot, BulkReferences references) {
        Site site = references.sitesById().get(lot.getSiteId());
        if (site == null) return null;
        Long lotLocationId = normalizeLocation(lot.getLocationId());
        boolean siteUsesLocation = Boolean.TRUE.equals(site.getIsLocation());
        if (siteUsesLocation != (lotLocationId != null)) return null;
        Long locationId = siteUsesLocation ? lotLocationId : null;
        return new StorageKey(lot.getItemId(), lot.getSiteId(), lot.getWarehouseId(), locationId);
    }

    private boolean usesBaseUnit(Long itemId, String unit, BulkReferences references) {
        Item item = references.itemsById().get(itemId);
        return item != null && Objects.equals(
                normalizeCode(item.getUnit()), normalizeCode(unit));
    }

    private TransferSourceBulkRowResponse validBulkRow(
            ResolvedBulkRow row,
            BaseAvailabilitySnapshot snapshot
    ) {
        String pricingMethod = ApplicationConstants.PricingMethod.canonicalValue(
                row.item().getPricingMethod());
        boolean lotManaged = Boolean.TRUE.equals(row.item().getLotManaged());
        return TransferSourceBulkRowResponse.builder()
                .rowIndex(row.rowIndex())
                .checkId(row.request().getCheckId())
                .valid(true)
                .infoMessages(List.of())
                .itemId(row.item().getId())
                .itemCode(row.item().getCode())
                .itemName(row.item().getName())
                .lotManaged(lotManaged)
                .lotSelectionRequired(TransferV2TransactionBusiness.requiresSpecificLot(
                        lotManaged, pricingMethod))
                .pricingMethod(pricingMethod)
                .siteId(row.site().getId())
                .siteCode(row.site().getCode())
                .siteName(row.site().getName())
                .warehouseId(row.warehouse().getId())
                .warehouseCode(row.warehouse().getCode())
                .warehouseName(row.warehouse().getName())
                .locationId(row.location() == null ? null : row.location().getId())
                .locationCode(row.location() == null ? null : row.location().getCode())
                .locationName(row.location() == null ? null : row.location().getName())
                .baseUnit(row.baseUnit())
                .selectedUnit(row.selectedUnit())
                .lotCount(snapshot.lotCount())
                .lotAvailableBeforePendingBase(snapshot.lotBeforePending())
                .pendingTransferBase(snapshot.pending())
                .lotAvailableBase(snapshot.lotAvailable())
                .warehouseOnHandBase(snapshot.onHand())
                .warehouseAllocatedBase(snapshot.allocated())
                .warehouseAllocatedSoBase(snapshot.allocatedSo())
                .warehouseAllocatedGiBase(snapshot.allocatedGi())
                .warehouseHeldBase(snapshot.held())
                .warehouseAvailableBase(snapshot.warehouseAvailable())
                .warehouseAvailableAfterPendingBase(snapshot.warehouseAfterPending())
                .transferableAvailableBase(snapshot.transferable())
                .lotAvailableBeforePending(convertFromBase(
                        row.itemDTO(), row.selectedUnit(), snapshot.lotBeforePending()))
                .lotAvailable(convertFromBase(row.itemDTO(), row.selectedUnit(), snapshot.lotAvailable()))
                .pendingTransfer(convertFromBase(row.itemDTO(), row.selectedUnit(), snapshot.pending()))
                .warehouseOnHand(convertFromBase(row.itemDTO(), row.selectedUnit(), snapshot.onHand()))
                .warehouseAllocated(convertFromBase(row.itemDTO(), row.selectedUnit(), snapshot.allocated()))
                .warehouseAllocatedSo(convertFromBase(
                        row.itemDTO(), row.selectedUnit(), snapshot.allocatedSo()))
                .warehouseAllocatedGi(convertFromBase(
                        row.itemDTO(), row.selectedUnit(), snapshot.allocatedGi()))
                .warehouseHeld(convertFromBase(row.itemDTO(), row.selectedUnit(), snapshot.held()))
                .warehouseAvailable(convertFromBase(
                        row.itemDTO(), row.selectedUnit(), snapshot.warehouseAvailable()))
                .warehouseAvailableAfterPending(convertFromBase(
                        row.itemDTO(), row.selectedUnit(), snapshot.warehouseAfterPending()))
                .transferableAvailable(convertFromBase(
                        row.itemDTO(), row.selectedUnit(), snapshot.transferable()))
                .build();
    }

    private BigDecimal convertFromBase(ItemDTO item, String unit, BigDecimal baseQuantity) {
        TransferV2TransactionBusiness.UnitConversion conversion =
                TransferV2TransactionBusiness.convertToBase(item, unit, BigDecimal.ONE);
        return conversion == null ? BigDecimal.ZERO : baseQuantity.divide(
                conversion.baseQuantity(), MathContext.DECIMAL128);
    }

    private TransferSourceBulkRowResponse invalidBulkRow(
            int rowIndex,
            TransferSourceAvailabilityRequest request,
            BulkRowException error
    ) {
        InfoMessageDTO message = InfoMessageDTO.builder()
                .field(error.field)
                .message(MessageContext.getMessage(error.code.getMsg(), error.args))
                .build();
        return TransferSourceBulkRowResponse.builder()
                .rowIndex(rowIndex)
                .checkId(request == null ? null : request.getCheckId())
                .valid(false)
                .infoMessages(List.of(message))
                .itemId(request == null ? null : request.getItemId())
                .itemCode(request == null ? null : request.getItemCode())
                .siteId(request == null ? null : request.getSiteId())
                .siteCode(request == null ? null : request.getSiteCode())
                .warehouseId(request == null ? null : request.getWarehouseId())
                .warehouseCode(request == null ? null : request.getWarehouseCode())
                .locationId(request == null ? null : normalizeLocation(request.getLocationId()))
                .locationCode(request == null ? null : request.getLocationCode())
                .selectedUnit(request == null ? null : request.getUnit())
                .build();
    }

    private static BulkRowException rowError(
            String field,
            ApplicationConstants.ValidationCode code,
            Object... args
    ) {
        return new BulkRowException(field, code, args);
    }

    private static void addId(Set<Long> values, Long value) {
        if (value != null && value != 0L) values.add(value);
    }

    private static void addCode(Set<String> values, String value) {
        if (ObjectUtils.isNotEmpty(value)) values.add(normalizeCode(value));
    }

    private static <T> List<Set<T>> chunks(Set<T> values, int chunkSize) {
        if (values == null || values.isEmpty()) return List.of();
        List<T> list = new ArrayList<>(values);
        List<Set<T>> result = new ArrayList<>((list.size() + chunkSize - 1) / chunkSize);
        for (int start = 0; start < list.size(); start += chunkSize) {
            result.add(new LinkedHashSet<>(list.subList(start, Math.min(start + chunkSize, list.size()))));
        }
        return result;
    }

    private static <T> Map<Long, T> uniqueById(List<T> values, Function<T, Long> idGetter) {
        return values.stream().filter(Objects::nonNull).collect(Collectors.toMap(
                idGetter, Function.identity(), (left, right) -> left, LinkedHashMap::new));
    }

    private static <T> Map<String, T> uniqueByCode(List<T> values, Function<T, String> codeGetter) {
        return values.stream().filter(Objects::nonNull)
                .filter(value -> ObjectUtils.isNotEmpty(codeGetter.apply(value)))
                .collect(Collectors.toMap(
                        value -> normalizeCode(codeGetter.apply(value)), Function.identity(),
                        (left, right) -> left, LinkedHashMap::new));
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

    private record BulkReferences(
            Map<Long, Item> itemsById,
            Map<String, Item> itemsByCode,
            Map<Long, ItemDTO> itemDtos,
            Map<Long, Site> sitesById,
            Map<String, Site> sitesByCode,
            Map<Long, Warehouse> warehousesById,
            Map<String, Warehouse> warehousesByCode,
            Map<Long, WarehouseLocation> locationsById,
            Map<String, WarehouseLocation> locationsByCode
    ) {}

    private record ResolvedBulkRow(
            int rowIndex,
            TransferSourceAvailabilityRequest request,
            Item item,
            ItemDTO itemDTO,
            Site site,
            Warehouse warehouse,
            WarehouseLocation location,
            String baseUnit,
            String selectedUnit,
            StorageKey storageKey
    ) {}

    private record StorageKey(
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long locationId
    ) {}

    private record BaseAvailabilitySnapshot(
            int lotCount,
            BigDecimal lotBeforePending,
            BigDecimal pending,
            BigDecimal lotAvailable,
            BigDecimal onHand,
            BigDecimal allocated,
            BigDecimal allocatedSo,
            BigDecimal allocatedGi,
            BigDecimal held,
            BigDecimal warehouseAvailable,
            BigDecimal warehouseAfterPending,
            BigDecimal transferable
    ) {
        private static BaseAvailabilitySnapshot empty() {
            return new BaseAvailabilitySnapshot(
                    0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }

    private final class WarehouseAccumulator {
        private BigDecimal onHand = BigDecimal.ZERO;
        private BigDecimal allocated = BigDecimal.ZERO;
        private BigDecimal allocatedSo = BigDecimal.ZERO;
        private BigDecimal allocatedGi = BigDecimal.ZERO;
        private BigDecimal available = BigDecimal.ZERO;

        private void add(ItemWarehouse inventory) {
            onHand = onHand.add(nonNegative(inventory.getOnHand()));
            allocated = allocated.add(nonNegative(inventory.getAllocated()));
            allocatedSo = allocatedSo.add(nonNegative(inventory.getAllocatedSo()));
            allocatedGi = allocatedGi.add(nonNegative(inventory.getAllocatedGi()));
            available = available.add(nonNegative(inventory.getAvailable()));
        }
    }

    private static final class BulkRowException extends RuntimeException {
        private final String field;
        private final ApplicationConstants.ValidationCode code;
        private final Object[] args;

        private BulkRowException(
                String field,
                ApplicationConstants.ValidationCode code,
                Object[] args
        ) {
            this.field = field;
            this.code = code;
            this.args = args == null ? new Object[0] : args;
        }
    }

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
