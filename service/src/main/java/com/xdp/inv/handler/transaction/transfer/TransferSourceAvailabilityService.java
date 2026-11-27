package com.xdp.inv.handler.transaction.transfer;

import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.BaseDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.inv.dto.request.TransferSourceAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceBulkAvailabilityRequest;
import com.xdp.inv.dto.request.TransferSourceOptionsRequest;
import com.xdp.inv.dto.response.TransferLotAvailabilityResponse;
import com.xdp.inv.dto.response.TransferSourceBulkAvailabilityResponse;
import com.xdp.inv.dto.response.TransferSourceBulkRowResponse;
import com.xdp.inv.dto.response.TransferSourceCandidateResponse;
import com.xdp.inv.dto.response.TransferSourceAvailabilityResponse;
import com.xdp.inv.dto.response.TransferWarehouseBalanceResponse;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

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

    private final ItemWarehouseRepo itemWarehouseRepo;
    private final MdInventoryCatalog mdCatalog;
    private final LotMasterRepo lotMasterRepo;
    private final LotTransactionRepo lotTransactionRepo;

    @Transactional(readOnly = true)
    public List<TransferSourceAvailabilityResponse> getSourceOptions(
            RequestContext context, TransferSourceOptionsRequest request) {
        validateSourceOptions(context, request);
        BulkReferences references = loadBulkReferences(context, List.of(TransferSourceAvailabilityRequest.builder()
                .itemId(request.getItemId()).itemCode(request.getItemCode())
                .siteId(request.getSiteId()).siteCode(request.getSiteCode())
                .warehouseId(request.getWarehouseId()).warehouseCode(request.getWarehouseCode())
                .locationId(request.getLocationId()).locationCode(request.getLocationCode()).build()));
        List<TransferSourceAvailabilityRequest> exactRequests = findSourceRequests(context, request, references);
        BulkReferences exactReferences = loadBulkReferences(context, exactRequests);
        return exactRequests.stream().map(row -> getAvailability(context, row, true, exactReferences)).toList();
    }

    private int validateSourceOptions(RequestContext context, TransferSourceOptionsRequest request) {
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

        return limit;
    }

    /** Giai đoạn 2: bản cũ đọc quyền/danh mục Kho, giữ để đối chiếu.
    private List<TransferSourceAvailabilityRequest> findSourceRequests(
            RequestContext context, TransferSourceOptionsRequest request, BulkReferences references) {
        int limit = validateSourceOptions(context, request);
        Long companyId = context.getCompanyId();
        ItemDTO selectedItem = resolveItem(
                references, request.getItemCode(), request.getItemId(), false);
        SiteDTO selectedSite = resolveSite(
                references, request.getSiteCode(), request.getSiteId(), false);
        WarehouseLocationDTO selectedLocation = resolveLocationReference(
                references, request.getLocationCode(), request.getLocationId(), false);
        WarehouseDTO selectedWarehouse = resolveWarehouse(
                references, request.getWarehouseCode(), request.getWarehouseId(), false);
        if (selectedLocation != null) {
            WarehouseDTO locationWarehouse = resolveWarehouse(
                    references, null, selectedLocation.getWarehouseId(), true);
            if (selectedWarehouse != null
                    && !Objects.equals(selectedWarehouse.getId(), locationWarehouse.getId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
            selectedWarehouse = locationWarehouse;
        }
        if (selectedWarehouse != null) {
            SiteDTO warehouseSite = resolveSite(
                    references, null, selectedWarehouse.getSiteId(), true);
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

        return candidates.stream()
                .map(candidate -> TransferSourceAvailabilityRequest.builder()
                        .checkId(request.getCheckId())
                        .invHeaderId(request.getInvHeaderId())
                        .itemId(candidate.getItemId())
                        .warehouseId(candidate.getWarehouseId())
                        .locationId(normalizeLocation(candidate.getLocationId()))
                        .unit(request.getUnit())
                        .build())
                .toList();
    }
     */
    private List<TransferSourceAvailabilityRequest> findSourceRequests(
            RequestContext context, TransferSourceOptionsRequest request, BulkReferences references) {
        int limit = validateSourceOptions(context, request);
        Long companyId = context.getCompanyId();
        ItemDTO selectedItem = resolveItemReference(
                references, request.getItemCode(), request.getItemId(), false);
        SiteDTO selectedSite = resolveSite(
                references, request.getSiteCode(), request.getSiteId(), false);
        WarehouseLocationDTO selectedLocation = resolveLocationReference(
                references, request.getLocationCode(), request.getLocationId(), false);
        WarehouseDTO selectedWarehouse = resolveWarehouse(
                references, request.getWarehouseCode(), request.getWarehouseId(), false);
        if (selectedLocation != null) {
            WarehouseDTO locationWarehouse = resolveWarehouse(
                    references, null, selectedLocation.getWarehouseId(), true);
            if (selectedWarehouse != null
                    && !Objects.equals(selectedWarehouse.getId(), locationWarehouse.getId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
            selectedWarehouse = locationWarehouse;
        }
        if (selectedWarehouse != null) {
            SiteDTO warehouseSite = resolveSite(
                    references, null, selectedWarehouse.getSiteId(), true);
            if (selectedSite != null && !Objects.equals(selectedSite.getId(), warehouseSite.getId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_validate_not_equals_site_id);
            }
            selectedSite = warehouseSite;
        }

        // Tra cứu chỉ trả nguồn cho hàng lưu kho; hàng dịch vụ hợp lệ tại MD không có nguồn điều chuyển.
        // Giữ kiểm tra tham chiếu phía trên; luồng xem tồn chính xác/lưu/duyệt vẫn bắt buộc hàng lưu kho.
        if (selectedItem != null && !Boolean.TRUE.equals(selectedItem.getStock())) {
            return List.of();
        }

        // EXISTS lô khả dụng trong query cũ khiến tập nguồn cuối cùng chính là các bucket lô này.
        // Đọc ứng viên chưa LIMIT; áp quyền MD và quan hệ Site/Kho/vị trí trước distinct/limit.
        List<LotMaster> candidates = itemWarehouseRepo.findTransferSourceCandidates(companyId, context.getRequester(),
                selectedItem == null ? -1L : selectedItem.getId(), selectedSite == null ? -1L : selectedSite.getId(),
                selectedWarehouse == null ? -1L : selectedWarehouse.getId(),
                selectedLocation == null ? -1L : selectedLocation.getId(),
                ApplicationConstants.STATUS_ACTIVE, Pageable.unpaged());

        if (candidates.isEmpty()) {
            return List.of();
        }
        BulkReferences masters=loadBulkReferences(context,candidates.stream().map(lot -> TransferSourceAvailabilityRequest.builder()
                .itemId(lot.getItemId()).siteId(lot.getSiteId()).warehouseId(lot.getWarehouseId())
                .locationId(normalizeLocation(lot.getLocationId())).build()).toList());
        Map<StorageKey,TransferSourceAvailabilityRequest> visible=new LinkedHashMap<>();
        for (LotMaster lot:candidates) {
            ItemDTO item=masters.itemsById().get(lot.getItemId());
            SiteDTO site=masters.sitesById().get(lot.getSiteId());
            WarehouseDTO warehouse=masters.warehousesById().get(lot.getWarehouseId());
            Long locationId=normalizeLocation(lot.getLocationId());
            WarehouseLocationDTO location=masters.locationsById().get(locationId);
            if (item==null || !Objects.equals(item.getStatus(),1) || !Boolean.TRUE.equals(item.getStock())
                    || site==null || !Objects.equals(site.getStatus(),1)
                    || warehouse==null || !Objects.equals(warehouse.getStatus(),1)
                    || !Objects.equals(warehouse.getSiteId(),site.getId())
                    || !mdCatalog.canReadSite(context,site,masters.siteRoles().get(site.getId()),lot.getCreateBy())) {
                continue;
            }
            boolean physical=Boolean.TRUE.equals(site.getIsLocation());
            if (physical != (locationId!=null) || physical && (location==null || !Objects.equals(location.getStatus(),1)
                    || !Boolean.TRUE.equals(location.getIsLeaf()) || !Objects.equals(location.getWarehouseId(),warehouse.getId()))) {
                continue;
            }
            StorageKey key=new StorageKey(item.getId(),site.getId(),warehouse.getId(),locationId);
            visible.putIfAbsent(key,TransferSourceAvailabilityRequest.builder().checkId(request.getCheckId())
                    .invHeaderId(request.getInvHeaderId()).itemId(item.getId()).warehouseId(warehouse.getId())
                    .locationId(locationId).unit(request.getUnit()).build());
        }
        return visible.values().stream().limit(limit).toList();
    }

    @Transactional(readOnly = true)
    public List<TransferSourceAvailabilityResponse> getAvailabilities(
            RequestContext context, List<TransferSourceAvailabilityRequest> requests) {
        if (context == null || requests == null || requests.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        if (requests.size() > MAX_BATCH_SIZE || requests.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        // Resolve danh mục của cả payload trước vòng mở rộng nguồn; không HTTP MD theo từng dòng.
        BulkReferences initialReferences = loadBulkReferences(context, requests);
        List<List<TransferSourceAvailabilityRequest>> groups = new ArrayList<>();
        List<TransferSourceAvailabilityRequest> expanded = new ArrayList<>();
        boolean hasProgressiveRows = false;
        for (TransferSourceAvailabilityRequest request : requests) {
            boolean progressive = !hasStorageReference(request);
            List<TransferSourceAvailabilityRequest> group = progressive
                    ? findSourceRequests(context, toOptionsRequest(request), initialReferences)
                    : List.of(request);
            hasProgressiveRows |= progressive;
            groups.add(group);
            expanded.addAll(group);
        }
        BulkReferences references = hasProgressiveRows
                ? loadBulkReferences(context, expanded) : initialReferences;
        Map<SourceKey, TransferSourceAvailabilityResponse> snapshots = new LinkedHashMap<>();
        Map<SourceKey, TransferSourceAvailabilityResponse> filteredSnapshots = new LinkedHashMap<>();
        List<TransferSourceAvailabilityResponse> responses = new ArrayList<>();
        for (int index = 0; index < requests.size(); index++) {
            boolean filterReadPermission = !hasStorageReference(requests.get(index));
            Map<SourceKey, TransferSourceAvailabilityResponse> cache = filterReadPermission
                    ? filteredSnapshots : snapshots;
            for (TransferSourceAvailabilityRequest request : groups.get(index)) {
                SourceKey key = SourceKey.of(request);
                TransferSourceAvailabilityResponse snapshot = cache.computeIfAbsent(key,
                        ignored -> getAvailability(context, request, filterReadPermission, references));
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
        if (context == null || request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        return getAvailability(context, request, filterReadPermission, loadBulkReferences(context, List.of(request)));
    }

    private TransferSourceAvailabilityResponse getAvailability(
            RequestContext context, TransferSourceAvailabilityRequest request, boolean filterReadPermission,
            BulkReferences references
    ) {
        if (context == null || request == null
                || !hasReference(request.getItemCode(), request.getItemId())
                || (!hasReference(request.getWarehouseCode(), request.getWarehouseId())
                    && !hasReference(request.getLocationCode(), request.getLocationId()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }

        Long companyId = context.getCompanyId();
        ItemDTO item = resolveItem(references, request.getItemCode(), request.getItemId(), true);
        ItemDTO itemDTO = item;

        WarehouseLocationDTO requestedLocation = resolveLocationReference(
                references, request.getLocationCode(), request.getLocationId(), false);
        WarehouseDTO warehouse = resolveWarehouse(
                references, request.getWarehouseCode(), request.getWarehouseId(), false);
        if (requestedLocation != null) {
            WarehouseDTO locationWarehouse = resolveWarehouse(
                    references, null, requestedLocation.getWarehouseId(), true);
            if (warehouse != null && !Objects.equals(warehouse.getId(), locationWarehouse.getId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
            warehouse = locationWarehouse;
        }
        if (warehouse == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        final WarehouseDTO resolvedWarehouse = warehouse;
        SiteDTO site = resolveSite(references, request.getSiteCode(), request.getSiteId(), false);
        SiteDTO warehouseSite = resolveSite(references, null, resolvedWarehouse.getSiteId(), true);
        if (site != null && !Objects.equals(site.getId(), warehouseSite.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_not_equals_site_id);
        }
        site = warehouseSite;
        WarehouseLocationDTO location = resolveLocation(site, resolvedWarehouse, requestedLocation);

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
            SiteDTO readSite = site;
            String role = references.siteRoles().get(site.getId());
            lots = lots.stream().filter(lot -> mdCatalog.canReadSite(context,readSite,role,lot.getCreateBy())).toList();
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

        Map<Long, ItemDTO> itemsById = new HashMap<>(itemIds.isEmpty() ? Map.of()
                : mdCatalog.itemsWithExchangesByIds(context, itemIds));
        Map<String, ItemDTO> itemsByCode = new HashMap<>(itemCodes.isEmpty() ? Map.of()
                : mdCatalog.itemsWithExchangesByCodes(context, itemCodes));
        itemsByCode.values().forEach(item -> itemsById.putIfAbsent(item.getId(), item));
        itemsById.values().forEach(item -> itemsByCode.putIfAbsent(normalizeCode(item.getCode()), item));

        Map<Long, WarehouseLocationDTO> locationsById = new HashMap<>(locationIds.isEmpty() ? Map.of()
                : mdCatalog.locationsByIds(context, locationIds));
        Map<String, WarehouseLocationDTO> locationsByCode = new HashMap<>(locationCodes.isEmpty() ? Map.of()
                : mdCatalog.locationsByCodes(context, locationCodes));
        locationsByCode.values().forEach(location -> locationsById.putIfAbsent(location.getId(), location));
        List<WarehouseLocationDTO> locations = new ArrayList<>(locationsById.values());
        locations.forEach(location -> addId(warehouseIds, location.getWarehouseId()));

        Map<Long, WarehouseDTO> warehousesById = new HashMap<>(warehouseIds.isEmpty() ? Map.of()
                : mdCatalog.warehousesByIds(context, warehouseIds));
        Map<String, WarehouseDTO> warehousesByCode = new HashMap<>(warehouseCodes.isEmpty() ? Map.of()
                : mdCatalog.warehousesByCodes(context, warehouseCodes));
        warehousesByCode.values().forEach(warehouse -> warehousesById.putIfAbsent(warehouse.getId(), warehouse));
        List<WarehouseDTO> warehouses = new ArrayList<>(warehousesById.values());
        warehouses.forEach(warehouse -> addId(siteIds, warehouse.getSiteId()));

        Map<Long, SiteDTO> sitesById = new HashMap<>(siteIds.isEmpty() ? Map.of()
                : mdCatalog.sitesByIds(context, siteIds));
        Map<String, SiteDTO> sitesByCode = new HashMap<>(siteCodes.isEmpty() ? Map.of()
                : mdCatalog.sitesByCodes(context, siteCodes));
        sitesByCode.values().forEach(site -> sitesById.putIfAbsent(site.getId(), site));
        List<SiteDTO> sites = new ArrayList<>(sitesById.values());
        Map<Long, ItemDTO> itemDtos = itemsById;
        return new BulkReferences(
                itemsById, itemsByCode, itemDtos,
                uniqueById(sites, SiteDTO::getId), uniqueByCode(sites, SiteDTO::getCode),
                uniqueById(warehouses, WarehouseDTO::getId), uniqueByCode(warehouses, WarehouseDTO::getCode),
                uniqueById(locations, WarehouseLocationDTO::getId),
                uniqueByCode(locations, WarehouseLocationDTO::getCode),
                sitesById.isEmpty() ? Map.of() : mdCatalog.siteRoles(context, sitesById.keySet()));
    }

    private ResolvedBulkRow resolveBulkRow(
            int rowIndex,
            TransferSourceAvailabilityRequest request,
            BulkReferences references
    ) {
        if (request == null) {
            throw rowError("request", ApplicationConstants.ValidationCode.request_required);
        }

        ItemDTO item = resolveBulkItem(request, references);
        WarehouseLocationDTO requestedLocation = resolveBulkLocation(request, references);
        WarehouseDTO warehouse = resolveBulkWarehouse(request, references);
        if (requestedLocation != null) {
            WarehouseDTO locationWarehouse = references.warehousesById().get(requestedLocation.getWarehouseId());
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

        SiteDTO requestedSite = resolveBulkSite(request, references);
        SiteDTO site = references.sitesById().get(warehouse.getSiteId());
        if (site == null || !isActive(site)) {
            throw rowError("site",
                    ApplicationConstants.ValidationCode.inv_header_validate_not_found_site_detail,
                    warehouse.getSiteId());
        }
        if (requestedSite != null && !Objects.equals(requestedSite.getId(), site.getId())) {
            throw rowError("warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_equals_site_id);
        }

        WarehouseLocationDTO location = resolveBulkStorageLocation(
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

    private ItemDTO resolveBulkItem(
            TransferSourceAvailabilityRequest request,
            BulkReferences references
    ) {
        ItemDTO byCode = ObjectUtils.isEmpty(request.getItemCode()) ? null
                : references.itemsByCode().get(normalizeCode(request.getItemCode()));
        ItemDTO byId = request.getItemId() == null ? null
                : references.itemsById().get(request.getItemId());
        if (!hasReference(request.getItemCode(), request.getItemId())
                || ObjectUtils.isNotEmpty(request.getItemCode()) && byCode == null
                || request.getItemId() != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw rowError("item", ApplicationConstants.ValidationCode.item_validate_not_found_id);
        }
        ItemDTO item = byCode != null ? byCode : byId;
        if (!isActiveStockItem(item)) {
            throw rowError("item", ApplicationConstants.ValidationCode.item_validate_not_found_id);
        }
        return item;
    }

    private WarehouseDTO resolveBulkWarehouse(
            TransferSourceAvailabilityRequest request,
            BulkReferences references
    ) {
        WarehouseDTO byCode = ObjectUtils.isEmpty(request.getWarehouseCode()) ? null
                : references.warehousesByCode().get(normalizeCode(request.getWarehouseCode()));
        WarehouseDTO byId = request.getWarehouseId() == null ? null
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
        WarehouseDTO warehouse = byCode != null ? byCode : byId;
        if (warehouse != null && !isActive(warehouse)) {
            throw rowError("warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found_detail,
                    warehouse.getCode());
        }
        return warehouse;
    }

    private SiteDTO resolveBulkSite(
            TransferSourceAvailabilityRequest request,
            BulkReferences references
    ) {
        SiteDTO byCode = ObjectUtils.isEmpty(request.getSiteCode()) ? null
                : references.sitesByCode().get(normalizeCode(request.getSiteCode()));
        SiteDTO byId = request.getSiteId() == null ? null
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
        SiteDTO site = byCode != null ? byCode : byId;
        if (site != null && !isActive(site)) {
            throw rowError("site",
                    ApplicationConstants.ValidationCode.inv_header_validate_not_found_site_detail,
                    site.getCode());
        }
        return site;
    }

    private WarehouseLocationDTO resolveBulkLocation(
            TransferSourceAvailabilityRequest request,
            BulkReferences references
    ) {
        Long locationId = normalizeLocation(request.getLocationId());
        WarehouseLocationDTO byCode = ObjectUtils.isEmpty(request.getLocationCode()) ? null
                : references.locationsByCode().get(normalizeCode(request.getLocationCode()));
        WarehouseLocationDTO byId = locationId == null ? null
                : references.locationsById().get(locationId);
        if (ObjectUtils.isNotEmpty(request.getLocationCode()) && byCode == null
                || locationId != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw rowError("location",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
        }
        WarehouseLocationDTO location = byCode != null ? byCode : byId;
        if (location != null && !isActive(location)) {
            throw rowError("location",
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
        }
        return location;
    }

    private WarehouseLocationDTO resolveBulkStorageLocation(
            SiteDTO site,
            WarehouseDTO warehouse,
            WarehouseLocationDTO location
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
        SiteDTO site = references.sitesById().get(inventory.getSiteId());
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
        SiteDTO site = references.sitesById().get(lot.getSiteId());
        if (site == null) return null;
        Long lotLocationId = normalizeLocation(lot.getLocationId());
        boolean siteUsesLocation = Boolean.TRUE.equals(site.getIsLocation());
        if (siteUsesLocation != (lotLocationId != null)) return null;
        Long locationId = siteUsesLocation ? lotLocationId : null;
        return new StorageKey(lot.getItemId(), lot.getSiteId(), lot.getWarehouseId(), locationId);
    }

    private boolean usesBaseUnit(Long itemId, String unit, BulkReferences references) {
        ItemDTO item = references.itemsById().get(itemId);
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

    private WarehouseLocationDTO resolveLocation(
            SiteDTO site,
            WarehouseDTO warehouse,
            WarehouseLocationDTO location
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

    private ItemDTO resolveItem(
            BulkReferences references,
            String itemCode,
            Long itemId,
            boolean required
    ) {
        ItemDTO item = resolveItemReference(references, itemCode, itemId, required);
        if (item != null && !Boolean.TRUE.equals(item.getStock())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
        }
        return item;
    }

    private ItemDTO resolveItemReference(
            BulkReferences references,
            String itemCode,
            Long itemId,
            boolean required
    ) {
        ItemDTO byCode = ObjectUtils.isEmpty(itemCode) ? null
                : references.itemsByCode().get(normalizeCode(itemCode));
        ItemDTO byId = itemId == null ? null
                : references.itemsById().get(itemId);
        if (ObjectUtils.isNotEmpty(itemCode) && byCode == null
                || itemId != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
        }
        ItemDTO item = byCode != null ? byCode : byId;
        if (item == null) {
            if (required) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
            }
            return null;
        }
        if (!isActive(item)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive);
        }
        return item;
    }

    private WarehouseDTO resolveWarehouse(
            BulkReferences references,
            String warehouseCode,
            Long warehouseId,
            boolean required
    ) {
        WarehouseDTO byCode = ObjectUtils.isEmpty(warehouseCode) ? null
                : references.warehousesByCode().get(normalizeCode(warehouseCode));
        WarehouseDTO byId = warehouseId == null ? null
                : references.warehousesById().get(warehouseId);
        if (ObjectUtils.isNotEmpty(warehouseCode) && byCode == null
                || warehouseId != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found_detail,
                    ObjectUtils.isNotEmpty(warehouseCode) ? warehouseCode : warehouseId);
        }
        WarehouseDTO warehouse = byCode != null ? byCode : byId;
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

    private SiteDTO resolveSite(
            BulkReferences references,
            String siteCode,
            Long siteId,
            boolean required
    ) {
        SiteDTO byCode = ObjectUtils.isEmpty(siteCode) ? null
                : references.sitesByCode().get(normalizeCode(siteCode));
        SiteDTO byId = siteId == null ? null
                : references.sitesById().get(siteId);
        if (ObjectUtils.isNotEmpty(siteCode) && byCode == null
                || siteId != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_not_found_site_detail,
                    ObjectUtils.isNotEmpty(siteCode) ? siteCode : siteId);
        }
        SiteDTO site = byCode != null ? byCode : byId;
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

    private WarehouseLocationDTO resolveLocationReference(
            BulkReferences references,
            String locationCode,
            Long locationId,
            boolean required
    ) {
        WarehouseLocationDTO byCode = ObjectUtils.isEmpty(locationCode) ? null
                : references.locationsByCode().get(normalizeCode(locationCode));
        WarehouseLocationDTO byId = normalizeLocation(locationId) == null ? null
                : references.locationsById().get(normalizeLocation(locationId));
        if (ObjectUtils.isNotEmpty(locationCode) && byCode == null
                || normalizeLocation(locationId) != null && byId == null
                || byCode != null && byId != null && !Objects.equals(byCode.getId(), byId.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
        }
        WarehouseLocationDTO location = byCode != null ? byCode : byId;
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

    private boolean isActiveStockItem(ItemDTO item) {
        return isActive(item) && Boolean.TRUE.equals(item.getStock());
    }

    private boolean isActive(BaseDTO entity) {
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
            Map<Long, ItemDTO> itemsById,
            Map<String, ItemDTO> itemsByCode,
            Map<Long, ItemDTO> itemDtos,
            Map<Long, SiteDTO> sitesById,
            Map<String, SiteDTO> sitesByCode,
            Map<Long, WarehouseDTO> warehousesById,
            Map<String, WarehouseDTO> warehousesByCode,
            Map<Long, WarehouseLocationDTO> locationsById,
            Map<String, WarehouseLocationDTO> locationsByCode,
            Map<Long, String> siteRoles
    ) {}

    private record ResolvedBulkRow(
            int rowIndex,
            TransferSourceAvailabilityRequest request,
            ItemDTO item,
            ItemDTO itemDTO,
            SiteDTO site,
            WarehouseDTO warehouse,
            WarehouseLocationDTO location,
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
