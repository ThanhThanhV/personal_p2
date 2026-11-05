package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.dto.projection.GiDoDraftReference;
import com.xdp.inv.dto.projection.GiDoHoldDetail;
import com.xdp.inv.dto.projection.GiDoIssueLine;
import com.xdp.inv.dto.projection.GiDoUsageSummary;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.service.external.DoInventoryReferenceClient;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationPolicy;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_so.sdk.dto.DoHeaderDTO;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import com.xdp.scm_so.sdk.dto.SoHeaderDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.inv.utils.MapUtils.safe;
import static com.xdp.scm_inv.sdk.utils.CommonUtils.hasWarehouseLocation;
import static com.xdp.scm_inv.sdk.utils.CommonUtils.mdLocationLabel;
import static com.xdp.scm_inv.sdk.utils.CommonUtils.mdWarehouseLabel;
import static com.xdp.scm_inv.sdk.utils.StringUtils.displayOrPlaceholder;
import static com.xdp.scm_inv.sdk.utils.StringUtils.isNotBlank;

/**
 * Đối soát phiếu xuất lấy nguồn từ DO: GI → DO → SO (nếu có) → allocation và tồn kho.
 *
 * Lưu/gửi duyệt kiểm toàn bộ ảnh cuối của GI; ghi sổ kiểm thêm phần giữ của chính GI đã gửi duyệt.
 * Mỗi lượt nạp nguồn/master/tồn theo batch trước vòng tính; vòng tính chỉ tra map và quy đổi bằng Item đã nạp.
 * Bán hàng sở hữu ref_usage DO–GI, Inventory sở hữu giữ hàng và tồn thực tế.
 * GI_SO và các message key gi_so là contract hiện hữu, còn đối tượng nguồn của luồng này luôn là DO.
 */
@Service
@RequiredArgsConstructor
public class GiDoReferenceService {
    private static final String POLICY = "policy";

    private final DoInventoryReferenceClient sales;
    private final InvTransactionRepo transactions;
    private final ItemWarehouseAllocationRepo allocations;
    private final MdItemExchangeService mdItemExchangeService;
    private final ItemWarehouseService stocks;
    private final MdInventoryCatalog mdCatalog;

    /**
     * Kết quả dùng chung cho chuyển giữ SO → GI và ghi sổ: parents/quantities cùng khóa ID dòng GI,
     * quantities theo đơn vị gốc; usages là snapshot đã được SO chuẩn hóa để ghi/bù đúng cặp DO–GI.
     */
    public record DoIssuePlan(Map<Long, ItemWarehouseAllocation> parents, Map<Long, BigDecimal> quantities,
                              List<RefUsageSoDTO> usages) {
        public DoIssuePlan(Map<Long, ItemWarehouseAllocation> parents, Map<Long, BigDecimal> quantities) {
            this(parents, quantities, List.of());
        }

        public static DoIssuePlan empty() {
            return new DoIssuePlan(Map.of(), Map.of(), List.of());
        }
    }

    public boolean supportsDoReference(InvHeader header) {
        return TransactionType.GI_SO.getValue().equals(header.getTransType())
                && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType());
    }

    /** Lưu hoặc gửi duyệt: loại chính GI đang sửa khi tính các phiếu khác đã kéo từ DO. */
    @Transactional(readOnly = true)
    public DoIssuePlan validateDoReference(RequestContext context, InvHeader header) {
        return buildDoIssuePlan(context, header, false);
    }

    /** Ghi sổ: không giữ thêm lần nữa; chỉ cho tiêu thụ đúng allocation GI đã claim khi gửi duyệt. */
    @Transactional(readOnly = true)
    public DoIssuePlan validateDoReferenceForPosting(RequestContext context, InvHeaderDTO header) {
        return buildDoIssuePlan(context, InvHeader.builder().id(header.getId()).code(header.getCode())
                .transType(header.getTransType()).refType(header.getRefType()).build(), true);
    }

    /**
     * Chạy cuối transaction ghi sổ kho, sau tính tồn/giữ và chốt header.
     * HTTP bắt buộc còn trong transaction để SO từ chối thì rollback kho; callback chỉ bù khi rollback xác định.
     * Caller giữ khóa nguồn DO đến commit, không retry lại toàn bộ nghiệp vụ sau một lỗi commit/HTTP mơ hồ.
     */
    public void recordApprovedDoUsage(RequestContext context, DoIssuePlan plan) {
        if (plan.usages().isEmpty()) {
            return;
        }

        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new BusinessException(ValidationCode.inv_header_validate_transaction_required);
        }

        // Đăng ký trước HTTP: nếu kho rollback sau khi SO đã ghi thì hoàn đúng usage GI này.
        // UNKNOWN không tự release vì DB có thể đã commit; không tự chạy lại toàn bộ nghiệp vụ.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    sales.releaseDoGiUsages(context, plan.usages());
                }
            }
        });
        sales.recordDoGiUsages(context, plan.usages());
    }

    /**
     * Thứ tự đọc luồng: snapshot toàn GI → nạp DO/SO/master/giữ/tồn theo batch → kiểm từng dòng và cộng nhu cầu
     * chung DO/SO/bucket → chốt lại ref_usage tại SO. Không ghi tồn/allocation trong hàm lập plan này.
     * posting=false dùng SO remaining hoặc available; posting=true bắt buộc đúng claim GI, cộng lại duy nhất
     * phần GI đang sở hữu khi kiểm available và đối chiếu parent SO đã cấp. Mọi lượng so sánh dùng đơn vị gốc.
     * Khi gửi/ghi sổ, caller dùng khóa nguồn/bucket của workflow; snapshot ở lúc lưu vẫn phải kiểm lại sau.
     * plan.usages chỉ giữ snapshot của GI hiện tại để ghi/bù cuối.
     */
    private DoIssuePlan buildDoIssuePlan(RequestContext context, InvHeader header, boolean posting) {
        if (!supportsDoReference(header)) {
            return DoIssuePlan.empty();
        }

        // Đọc ảnh cuối một cursor và gom ID ngay lúc đọc: gồm dòng cũ không gửi lại, không còn dòng đã xóa.
        Set<Long> ids = new HashSet<>();
        Set<String> codes = new HashSet<>();
        Set<Long> lineIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        List<GiDoIssueLine> lines;
        try (Stream<GiDoIssueLine> stream = transactions.streamGiDoLines(context.getCompanyId(), header.getId())) {
            lines = stream.peek(line -> {
                if (line.refId() != null) {
                    ids.add(line.refId());
                }
                if (isNotBlank(line.refCode())) {
                    codes.add(line.refCode());
                }
                lineIds.add(line.id());
                itemIds.add(line.itemId());
                siteIds.add(line.siteId());
                warehouseIds.add(line.warehouseId());
                if (line.locationId() != null) {
                    locationIds.add(line.locationId());
                }
            }).toList();
        }
        if (lines.isEmpty()) {
            return DoIssuePlan.empty();
        }

        // Chỉ DO đã duyệt/còn lượng từ API for-inv mới hợp lệ. SO là nguồn phụ của DO, không phải ref GI.
        List<DoTransactionDTO> sourceRows = sales.getDoLinesForReference(context, ids, codes);
        Map<Long, DoTransactionDTO> sources = new LinkedHashMap<>();
        Set<String> soCodes = new HashSet<>();
        Set<Long> soIds = new HashSet<>();
        for (DoTransactionDTO source : sourceRows) {
            sources.putIfAbsent(source.getId(), source);
            if (isNotBlank(source.getRefHeaderCode())) {
                soCodes.add(source.getRefHeaderCode());
            }
            if (source.getRefId() != null) {
                soIds.add(source.getRefId());
            }
        }
        Map<String, DoTransactionDTO> sourcesByCode = sources.values().stream()
                .collect(Collectors.toMap(DoTransactionDTO::getCode, Function.identity()));
        Map<Long, DoTransactionDTO> approved = sources.isEmpty() ? Map.of()
                : sales.getApprovedDoLinesForInventory(context, sources.keySet()).stream()
                .collect(Collectors.toMap(DoTransactionDTO::getId, Function.identity()));
        Map<String, SoHeaderDTO> orders = sales.getSoHeadersByCodes(context, soCodes).stream()
                .collect(Collectors.toMap(SoHeaderDTO::getCode, Function.identity()));
        Map<Long, ItemWarehouseAllocation> soHolds = loadAllocationsByTransaction(context, soIds, AllocationType.SO);
        Map<Long, ItemWarehouseAllocation> ownHolds = posting
                ? loadAllocationsByTransaction(context, lineIds, AllocationType.GI) : Map.of();
        for (ItemWarehouseAllocation hold : soHolds.values()) {
            warehouseIds.add(hold.getWarehouseId());
            if (hold.getLocationId() != null) {
                locationIds.add(hold.getLocationId());
            }
        }

        // Master, bucket và người đang giữ được nạp trước vòng tính; báo lỗi không phát sinh N+1 để tìm tên phiếu.
        Map<Long, ItemDTO> items = mdItemExchangeService.loadMdItemsWithExchanges(context, itemIds);
        Map<String, ItemWarehouseDTO> inventory = stocks.getItemWarehouseDTOByIdsMap(
                context, siteIds, warehouseIds, itemIds);
        Map<Long, WarehouseDTO> warehouseNames = mdCatalog.warehousesByIds(context, warehouseIds);
        Map<Long, SiteDTO> siteNames = mdCatalog.sitesByIds(context, siteIds);
        Map<Long, WarehouseLocationDTO> locationNames = mdCatalog.locationsByIds(context, locationIds);
        // Nạp người đang giữ của mọi bucket một batch để lỗi thiếu tồn nêu đúng mã SO/DO/GI/request.
        Map<Long, String> holdDetails = loadStockReservationDetails(context, inventory.values().stream()
                .map(ItemWarehouseDTO::getId).collect(Collectors.toSet()));

        Map<Long, BigDecimal> used = new HashMap<>();
        // DO hiện trả quantity gốc; lượng đã lập GI phải lấy từ Inventory, loại chính phiếu đang sửa.
        if (!sources.isEmpty()) {
            Set<String> sourceCodes = new HashSet<>(sourcesByCode.keySet());
            try (Stream<GiDoUsageSummary> stream = transactions.streamOtherGiDoUsage(
                    context.getCompanyId(), header.getId(), sources.keySet(), sourceCodes)) {
                stream.forEach(row -> {
                    DoTransactionDTO source = row.refId() == null ? sourcesByCode.get(row.refCode())
                            : sources.get(row.refId());
                    if (source != null) {
                        used.merge(source.getId(), safe(row.quantity()), BigDecimal::add);
                    }
                });
            }
        }

        Map<Long, BigDecimal> requestedByDo = new HashMap<>();
        Map<Long, BigDecimal> requestedByHold = new HashMap<>();
        Map<Long, BigDecimal> requestedByStock = new HashMap<>();
        Map<Long, BigDecimal> freeByStock = new HashMap<>();
        Map<Long, BigDecimal> heldByStock = new HashMap<>();
        Map<Long, ItemWarehouseAllocation> parents = new LinkedHashMap<>();
        Map<Long, BigDecimal> quantities = new HashMap<>();
        Map<Long, BigDecimal> ownByStock = new HashMap<>();
        for (ItemWarehouseAllocation hold : ownHolds.values()) {
            if (active(hold)) {
                ownByStock.merge(hold.getItemWarehouseId(), safe(hold.getRemainingQuantity()), BigDecimal::add);
            }
        }

        // Một vòng cho các dòng GI: cộng dồn cùng DO/hold/bucket để nhiều dòng không dùng lại cùng số dư.
        List<RefUsageSoDTO> usageRequests = new ArrayList<>();
        for (GiDoIssueLine line : lines) {
            ItemDTO item = items.get(line.itemId());
            if (item == null) {
                throw new BusinessException(ValidationCode.item_validate_not_found);
            }
            DoTransactionDTO source = line.refId() == null ? sourcesByCode.get(line.refCode())
                    : sources.get(line.refId());
            if (source == null || !approved.containsKey(source.getId())
                    || (isNotBlank(line.refCode()) && !Objects.equals(line.refCode(), source.getCode()))
                    || (isNotBlank(line.refHeaderCode())
                    && !Objects.equals(line.refHeaderCode(), source.getHeaderCode()))) {
                throw new BusinessException(ValidationCode.gi_so_do_invalid, item.getCode(), item.getName(),
                        displayOrPlaceholder(line.refHeaderCode()), displayOrPlaceholder(line.refCode()));
            }
            DoTransactionDTO current = approved.get(source.getId());
            SiteDTO site = siteNames.get(line.siteId());
            WarehouseDTO issueWarehouse = warehouseNames.get(line.warehouseId());
            // Kiểm dữ liệu GI/DO trước; cấu hình hiện tại không được che mất lỗi cặp tham chiếu.
            validateDoStorage(item, site, issueWarehouse, line.locationId(), null, current);

            // DO và GI có thể khác đơn vị. So số lượng bằng đơn vị gốc, usage giữ đơn vị nhập để SO chuẩn hóa.
            BigDecimal quantity = mdItemExchangeService.convertQuantity(item.getId(), line.unit(), item.getUnit(),
                    line.quantity(), item);
            quantities.put(line.id(), quantity);
            usageRequests.add(RefUsageSoDTO.builder().sourceType(TransactionType.DO.getValue())
                    .sourceCode(source.getHeaderCode()).sourceTransId(source.getId())
                    .targetType(TransactionType.INV_GI.getValue()).targetCode(header.getCode()).targetTransId(line.id())
                    .targetItemCode(item.getCode()).quantity(line.quantity()).unit(line.unit()).build());
            BigDecimal limit = mdItemExchangeService.convertQuantity(item.getId(), current.getUnit(), item.getUnit(),
                    current.getQuantity(), item);
            BigDecimal requested = requestedByDo.merge(source.getId(), quantity, BigDecimal::add);
            BigDecimal remaining = limit.subtract(used.getOrDefault(source.getId(), BigDecimal.ZERO));
            if (quantity.signum() <= 0 || requested.compareTo(remaining) > 0) {
                throw new BusinessException(ValidationCode.gi_so_do_exceeded, item.getCode(), item.getName(),
                        source.getHeaderCode(), source.getCode(), remaining, requested, item.getUnit());
            }

            String stockKey = stocks.buildItemWarehouseKey(item.getUnit(), item.getId(), line.siteId(),
                    line.warehouseId(), line.locationId());
            ItemWarehouseDTO stock = inventory.get(stockKey);
            String warehouse = mdWarehouseLabel(warehouseNames.get(line.warehouseId()));
            String location = mdLocationLabel(line.locationId(), locationNames);
            if (stock == null) {
                throw new BusinessException(ValidationCode.gi_so_stock_missing, item.getCode(), item.getName(),
                        source.getHeaderCode(), displayOrPlaceholder(source.getRefHeaderCode()), warehouse, location);
            }

            ItemWarehouseAllocation own = ownHolds.get(line.id());

            // Phê duyệt không mượn giữ của GI khác, kể cả cùng hàng/kho; lượng claim phải bằng lượng sẽ xuất.
            if (posting && (own == null || !active(own)
                    || !Objects.equals(own.getHeaderId(), header.getId())
                    || !Objects.equals(own.getItemWarehouseId(), stock.getId())
                    || !Objects.equals(own.getItemId(), line.itemId())
                    || !Objects.equals(own.getSiteId(), line.siteId())
                    || !Objects.equals(own.getWarehouseId(), line.warehouseId()) || own.getLocationId() != null
                    || safe(own.getRemainingQuantity()).compareTo(quantity) != 0)) {
                throw new BusinessException(ValidationCode.gi_so_hold_invalid, item.getCode(), item.getName(),
                        source.getHeaderCode(), displayOrPlaceholder(source.getRefHeaderCode()), warehouse, location,
                        warehouse, location, own == null ? BigDecimal.ZERO : safe(own.getRemainingQuantity()),
                        quantity, item.getUnit());
            }
            boolean linkedSo = source.getRefId() != null || isNotBlank(source.getRefHeaderCode())
                    || isNotBlank(source.getRefCode());
            if (linkedSo) {
                SoHeaderDTO order = orders.get(source.getRefHeaderCode());
                if (order == null || source.getRefId() == null
                        || !Objects.equals(order.getStatus(), ApplicationConstants.STATUS_APPROVED)) {
                    throw new BusinessException(ValidationCode.gi_so_so_invalid, item.getCode(), item.getName(),
                            source.getHeaderCode(), displayOrPlaceholder(source.getRefHeaderCode()));
                }
                Object policy = order.getConfigs() == null ? AllocationPolicy.AUTO.getValue()
                        : order.getConfigs().getOrDefault(POLICY, AllocationPolicy.AUTO.getValue());
                String policyCode = policy == null ? "" : policy.toString().toUpperCase(Locale.ROOT);
                if (!Set.of(AllocationPolicy.AUTO.getValue(), AllocationPolicy.NONE.getValue(),
                        AllocationPolicy.MANUAL.getValue()).contains(policyCode)) {
                    throw new BusinessException(ValidationCode.gi_so_policy_mismatch, item.getCode(), item.getName(),
                            source.getHeaderCode(), order.getCode());
                }
                boolean reserved = AllocationPolicy.AUTO.getValue().equals(policyCode);
                ItemWarehouseAllocation so = soHolds.get(source.getRefId());
                if (reserved) {
                    // AUTO là yêu cầu có giữ, không phải bằng chứng đã giữ thành công. Thiếu parent SO
                    // phải dừng cả nháp/gửi/ghi sổ, kể cả khi GI đã có claim hoặc bucket còn tồn tự do.
                    if (so == null) {
                        throw new BusinessException(ValidationCode.gi_so_hold_missing,
                                header.getCode(), item.getCode(), item.getName(), source.getHeaderCode(),
                                order.getCode(), warehouse, quantity, item.getUnit());
                    }

                    // DO chỉ là tham chiếu. GI claim trực tiếp đúng giữ SO, cộng dồn cả khi nhiều DO cùng SO.
                    // SO RELEASED chỉ hợp lệ lúc ghi sổ nếu chính GI đã nhận phần giữ đó khi gửi duyệt.
                    boolean valid = Objects.equals(so.getHeaderId(), order.getId())
                            && Objects.equals(so.getItemId(), item.getId())
                            && Objects.equals(so.getSiteId(), line.siteId())
                            && Objects.equals(so.getWarehouseId(), line.warehouseId())
                            && so.getLocationId() == null
                            && Objects.equals(so.getItemWarehouseId(), stock.getId())
                            && (active(so)
                            || (posting && AllocationState.RELEASED.name().equals(so.getState())))
                            && (!posting || Objects.equals(own.getRefId(), so.getId()));
                    BigDecimal holdRequested = requestedByHold.merge(so.getId(), quantity, BigDecimal::add);
                    BigDecimal heldRemaining = safe(so.getRemainingQuantity());
                    if (posting && own != null) {
                        heldRemaining = heldRemaining.add(safe(own.getRemainingQuantity()));
                    }
                    if (!valid || (!posting && holdRequested.compareTo(heldRemaining) > 0)
                            || (posting && holdRequested.compareTo(safe(so.getExecutedQuantity())) > 0)) {
                        throw new BusinessException(ValidationCode.gi_so_hold_invalid, item.getCode(), item.getName(),
                                source.getHeaderCode(), order.getCode(), warehouse, location,
                                mdWarehouseLabel(warehouseNames.get(so.getWarehouseId())),
                                mdLocationLabel(so.getLocationId(), locationNames),
                                heldRemaining,
                                holdRequested, item.getUnit());
                    }
                    parents.put(line.id(), so);
                } else if ((posting && own.getRefId() != null)
                        || (so != null && (safe(so.getRemainingQuantity()).signum() > 0
                        || safe(so.getExecutedQuantity()).signum() > 0))) {
                    throw new BusinessException(ValidationCode.gi_so_policy_mismatch, item.getCode(), item.getName(),
                            source.getHeaderCode(), order.getCode());
                }
            } else if (posting && own.getRefId() != null) {
                throw new BusinessException(ValidationCode.gi_so_policy_mismatch, item.getCode(), item.getName(),
                        source.getHeaderCode(), "—");
            }

            // Nháp tách nhu cầu từ giữ SO và từ available; ghi sổ cộng lại duy nhất giữ hiện tại của GI này.
            BigDecimal total = requestedByStock.merge(stock.getId(), quantity, BigDecimal::add);
            BigDecimal held = parents.containsKey(line.id())
                    ? heldByStock.merge(stock.getId(), quantity, BigDecimal::add)
                    : heldByStock.getOrDefault(stock.getId(), BigDecimal.ZERO);
            BigDecimal free = parents.containsKey(line.id()) ? freeByStock.getOrDefault(stock.getId(), BigDecimal.ZERO)
                    : freeByStock.merge(stock.getId(), quantity, BigDecimal::add);
            BigDecimal ownReserved = posting
                    ? ownByStock.getOrDefault(stock.getId(), BigDecimal.ZERO) : BigDecimal.ZERO;
            if (total.compareTo(safe(stock.getOnHand())) > 0
                    || total.compareTo(safe(stock.getAvailable()).add(ownReserved)) > 0 && posting
                    || (!posting && free.compareTo(safe(stock.getAvailable())) > 0)
                    || (!posting && held.compareTo(safe(stock.getAllocatedSo())) > 0)) {
                throw new BusinessException(ValidationCode.gi_so_stock_insufficient, item.getCode(), item.getName(),
                        source.getHeaderCode(), displayOrPlaceholder(source.getRefHeaderCode()), warehouse, location,
                        safe(stock.getOnHand()), safe(stock.getAllocated()), safe(stock.getAvailable()),
                        total, item.getUnit(), holdDetails.getOrDefault(stock.getId(), "—"));
            }
        }

        // SO sở hữu ref_usage chính thức. Gửi cả nháp/pending khác để không cộng hai lần usage đã có.
        if (!sources.isEmpty()) {
            try (Stream<GiDoDraftReference> stream = transactions.streamOtherGiDoDrafts(
                    context.getCompanyId(), header.getId(), sources.keySet())) {
                stream.forEach(row -> {
                    DoTransactionDTO source = sources.get(row.refId());
                    usageRequests.add(RefUsageSoDTO.builder().sourceType(TransactionType.DO.getValue())
                            .sourceCode(row.refHeaderCode()).sourceTransId(row.refId())
                            .targetType(TransactionType.INV_GI.getValue()).targetCode(row.headerCode())
                            .targetTransId(row.id()).targetItemCode(source.getItemCode())
                            .quantity(row.quantity()).unit(row.unit()).build());
                });
            }
        }
        List<RefUsageSoDTO> checked = sales.validateDoGiUsages(context, usageRequests);
        List<RefUsageSoDTO> ownUsages = checked.stream()
                .filter(usage -> Objects.equals(usage.getTargetCode(), header.getCode())).toList();
        if (posting && ownUsages.size() != lines.size()) {
            throw new BusinessException(ValidationCode.gi_so_source_unavailable);
        }
        return new DoIssuePlan(parents, quantities, ownUsages);
    }

    /** Allocation được index theo dòng nguồn; trùng một dòng là sai dữ liệu, không âm thầm chọn một bản giữ. */
    private Map<Long, ItemWarehouseAllocation> loadAllocationsByTransaction(RequestContext context, Set<Long> ids,
                                                                          AllocationType type) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        try (Stream<ItemWarehouseAllocation> stream = allocations.findData(context.getCompanyId(), Set.of(-1L),
                ids, type.getValue(), Set.of(AllocationState.CANCELLED.name()))) {
            Map<Long, ItemWarehouseAllocation> result = new HashMap<>();
            stream.filter(GiDoReferenceService::isActiveAllocationRecord).forEach(row -> {
                if (result.putIfAbsent(row.getTransactionId(), row) != null) {
                    throw new BusinessException(ValidationCode.gi_so_hold_duplicate);
                }
            });
            return result;
        }
    }

    /** Nạp tên các SO/DO đang giữ theo hai batch, sau đó chỉ định dạng thông báo trong bộ nhớ. */
    private Map<Long, String> loadStockReservationDetails(RequestContext context, Set<Long> stockIds) {
        if (stockIds.isEmpty()) {
            return Map.of();
        }
        Set<Long> soIds = new HashSet<>();
        Set<Long> doIds = new HashSet<>();
        List<GiDoHoldDetail> rows;
        try (Stream<GiDoHoldDetail> stream = allocations.streamGiDoHoldDetails(context.getCompanyId(), stockIds)) {
            rows = stream.peek(row -> {
                if (AllocationType.SO.getValue().equals(row.type())) {
                    soIds.add(row.headerId());
                } else if (AllocationType.DO.getValue().equals(row.type())) {
                    doIds.add(row.headerId());
                }
            }).toList();
        }
        Map<Long, String> soCodes = sales.getSoHeadersByIds(context, soIds).stream()
                .collect(Collectors.toMap(SoHeaderDTO::getId, SoHeaderDTO::getCode));
        Map<Long, String> doCodes = sales.getDoHeadersByIds(context, doIds).stream()
                .collect(Collectors.toMap(DoHeaderDTO::getId, DoHeaderDTO::getCode));
        Map<Long, List<String>> byStock = new LinkedHashMap<>();
        for (GiDoHoldDetail row : rows) {
            String code = AllocationType.SO.getValue().equals(row.type()) ? soCodes.get(row.headerId())
                    : AllocationType.DO.getValue().equals(row.type()) ? doCodes.get(row.headerId())
                    : row.issueCode() != null ? row.issueCode() : row.requestCode();
            byStock.computeIfAbsent(row.itemWarehouseId(), key -> new ArrayList<>())
                    .add(row.type() + " " + displayOrPlaceholder(code) + ": "
                            + row.remainingQuantity().stripTrailingZeros().toPlainString());
        }
        return byStock.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                entry -> String.join("; ", entry.getValue())));
    }

    /**
     * Dùng chung lúc kéo/lưu và ghi sổ, không truy cập DB/API.
     * Thứ tự bắt buộc: khớp item/Site/kho → chặn vị trí ở cả GI/DO → kiểm cấu hình Site/kho.
     * Cấu hình không được che lỗi nguồn hoặc tự chuyển một giao dịch cấp kho sang bucket vị trí.
     */
    public void validateDoStorage(ItemDTO item, SiteDTO site, WarehouseDTO warehouse,
                                  Long locationId, String locationCode, DoTransactionDTO source) {
        if (!Objects.equals(item.getCode(), source.getItemCode()) || site == null || warehouse == null
                || !Objects.equals(site.getCode(), source.getSiteCode())
                || !Objects.equals(warehouse.getCode(), source.getWarehouseCode())) {
            throw new BusinessException(ValidationCode.gi_so_do_mismatch, item.getCode(), item.getName(),
                    source.getHeaderCode(), source.getCode(), displayOrPlaceholder(source.getItemCode()),
                    displayOrPlaceholder(source.getItemName()),
                    displayOrPlaceholder(source.getSiteCode()), displayOrPlaceholder(source.getWarehouseCode()),
                    site == null ? "—" : site.getCode(), warehouse == null ? "—" : warehouse.getCode());
        }

        if (!Objects.equals(warehouse.getSiteId(), site.getId())) {
            throw new BusinessException(ValidationCode.gi_so_warehouse_site_invalid,
                    item.getCode(), item.getName(), source.getHeaderCode(),
                    displayOrPlaceholder(source.getRefHeaderCode()), site.getCode(), mdWarehouseLabel(warehouse),
                    displayOrPlaceholder(warehouse.getSiteCode()));
        }

        if (hasWarehouseLocation(locationId, locationCode, warehouse.getCode())
                || hasWarehouseLocation(source.getLocationId(), source.getLocationCode(), source.getWarehouseCode())) {
            throw new BusinessException(ValidationCode.gi_so_location_not_supported,
                    item.getCode(), item.getName(), source.getHeaderCode(), site.getCode(), warehouse.getCode(),
                    displayOrPlaceholder(source.getRefHeaderCode()), displayOrPlaceholder(locationCode),
                    displayOrPlaceholder(source.getLocationCode()),
                    hasWarehouseLocation(locationId, locationCode, warehouse.getCode()) ? "GI" : "DO");
        }

        // Kiểm lại master hiện hành lúc lưu/gửi/ghi sổ; SO cũ được duyệt không cho phép xuất tại Site đã dừng.
        if (!Objects.equals(site.getStatus(), ApplicationConstants.STATUS_ACTIVE)) {
            throw new BusinessException(ValidationCode.gi_so_site_inactive,
                    source.getHeaderCode(), displayOrPlaceholder(source.getRefHeaderCode()), item.getCode(),
                    item.getName(), site.getCode(), site.getName(), mdWarehouseLabel(warehouse));
        }

        if (Boolean.TRUE.equals(site.getIsLocation()) || isNotBlank(warehouse.getMaxLocationType())) {
            throw new BusinessException(ValidationCode.gi_so_storage_configuration_invalid,
                    item.getCode(), item.getName(), source.getHeaderCode(), site.getCode(), mdWarehouseLabel(warehouse),
                    Boolean.TRUE.equals(site.getIsLocation()), displayOrPlaceholder(warehouse.getMaxLocationType()));
        }
    }

    private static boolean isActiveAllocationRecord(ItemWarehouseAllocation allocation) {
        return Objects.equals(allocation.getStatus(), ApplicationConstants.STATUS_ACTIVE);
    }

    private static boolean active(ItemWarehouseAllocation allocation) {
        return AllocationState.HOLD.name().equals(allocation.getState())
                || AllocationState.CONFIRMED.name().equals(allocation.getState());
    }
}
