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
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.RefUsage;
import com.xdp.inv.repository.RefUsageRepo;
import com.xdp.lib.utils.SnowflakeId;
import lombok.extern.slf4j.Slf4j;
import java.time.Instant;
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
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import org.springframework.util.CollectionUtils;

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
@Slf4j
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
    private final RefUsageRepo refUsageRepo;
    private final org.springframework.beans.factory.ObjectProvider<com.xdp.inv.wms.service.WmsConfigService> wmsConfigServiceProvider;
    private final org.springframework.beans.factory.ObjectProvider<com.xdp.inv.wms.operation.repository.WmsTaskLineRepo> wmsTaskLineRepoProvider;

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

    public boolean supportsDoReference(RequestContext context, InvHeader header) {
        if (header == null || ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType())) {
            return false;
        }
        Long companyId = context != null && context.getCompanyId() != null ? context.getCompanyId() : header.getCompanyId();

        // Điều kiện 1 (Ưu tiên theo yêu cầu của người dùng): Kiểm tra phiếu có tồn tại ít nhất 1 dòng mang refType == 'DO'
        if (companyId != null && header.getId() != null
                && transactions.existsByCompanyIdAndInvHeaderIdAndRefType(companyId, header.getId(), "DO")) {
            return true;
        }

        // Điều kiện 2: transCode có cấu hình bật DO trong wms_transaction_ref_config
        if (companyId != null && StringUtils.isNotBlank(header.getTransCode())) {
            com.xdp.inv.wms.service.WmsConfigService wmsConfigService = wmsConfigServiceProvider.getIfAvailable();
            if (wmsConfigService != null && wmsConfigService.isRefSourceEnabled(companyId, header.getTransCode(), "EXPORT", "DO")) {
                return true;
            }
        }

        // Tương thích ngược: transType là GI-SO
        return TransactionType.GI_SO.getValue().equals(header.getTransType());
    }

    public boolean supportsDoReference(RequestContext context, InvHeaderDTO headerDTO) {
        if (headerDTO == null) {
            return false;
        }
        InvHeader header = InvHeader.builder()
                .id(headerDTO.getId())
                .companyId(headerDTO.getCompanyId() != null ? headerDTO.getCompanyId() : (context != null ? context.getCompanyId() : null))
                .transCode(headerDTO.getTransCode())
                .transType(headerDTO.getTransType())
                .refType(headerDTO.getRefType())
                .build();
        return supportsDoReference(context, header);
    }

    public boolean supportsDoReference(InvHeader header) {
        return supportsDoReference(null, header);
    }

    /** Lưu hoặc gửi duyệt: loại chính GI đang sửa khi tính các phiếu khác đã kéo từ DO. */
    @Transactional(readOnly = true)
    public DoIssuePlan validateDoReference(RequestContext context, InvHeader header) {
        return buildDoIssuePlan(context, header, false);
    }

    /** Ghi sổ: không giữ thêm lần nữa; chỉ cho tiêu thụ đúng allocation GI đã claim khi gửi duyệt. */
    @Transactional(readOnly = true)
    public DoIssuePlan validateDoReferenceForPosting(RequestContext context, InvHeaderDTO header) {
        return buildDoIssuePlan(context, InvHeader.builder()
                .id(header.getId())
                .code(header.getCode())
                .companyId(header.getCompanyId() != null ? header.getCompanyId() : (context != null ? context.getCompanyId() : null))
                .transCode(header.getTransCode())
                .transType(header.getTransType())
                .refType(header.getRefType())
                .build(), true);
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

        // 1. Kho tự lưu trực tiếp vào bảng inv_ref_usage
        List<RefUsage> toSave = new ArrayList<>();
        Instant now = Instant.now();
        String user = context.getRequester() != null ? context.getRequester() : "system";
        for (RefUsageSoDTO u : plan.usages()) {
            toSave.add(RefUsage.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .sourceType(ApplicationConstants.TransactionType.DO.getValue())
                    .sourceHeaderCode(u.getSourceCode())
                    .sourceLineId(u.getSourceTransId())
                    .targetType(ApplicationConstants.TransactionType.INV_GI.getValue())
                    .targetHeaderCode(u.getTargetCode())
                    .targetLineId(u.getTargetTransId())
                    .invTransactionId(u.getTargetTransId())
                    .itemCode(u.getTargetItemCode())
                    .quantity(u.getQuantity())
                    .state(ApplicationConstants.AllocationState.EXECUTED.name())
                    .createDate(now)
                    .createBy(user)
                    .modifiedDate(now)
                    .updateBy(user)
                    .build());
        }
        refUsageRepo.saveAll(toSave);

        // 2. Rollback hook
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        cancelDoUsageByGi(context, plan.usages().get(0).getTargetCode());
                    } catch (Exception ignored) {}
                    try {
                        sales.releaseDoGiUsages(context, plan.usages());
                    } catch (Exception ignored) {}
                }
            }
        });

        try {
            sales.recordDoGiUsages(context, plan.usages());
        } catch (Exception e) {
            log.warn("Sync recordDoGiUsages to sales warning: {}", e.getMessage());
        }
    }

    public void cancelDoUsageByGi(RequestContext context, String giHeaderCode) {
        List<RefUsage> usages = refUsageRepo.findByCompanyIdAndTargetTypeAndTargetHeaderCode(
                context.getCompanyId(), ApplicationConstants.TransactionType.INV_GI.getValue(), giHeaderCode);
        if (!usages.isEmpty()) {
            Instant now = Instant.now();
            String user = context.getRequester() != null ? context.getRequester() : "system";
            for (RefUsage u : usages) {
                u.setState(ApplicationConstants.AllocationState.CANCELLED.name());
                u.setModifiedDate(now);
                u.setUpdateBy(user);
            }
            refUsageRepo.saveAll(usages);
        }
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
        if (!supportsDoReference(context, header)) {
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
        Set<Long> doHeaderIds = new HashSet<>();
        for (DoTransactionDTO source : sourceRows) {
            if (source.getHeaderId() != null) {
                doHeaderIds.add(source.getHeaderId());
            }
        }
        Map<Long, DoHeaderDTO> doHeaders = doHeaderIds.isEmpty() ? Map.of()
                : sales.getDoHeadersByIds(context, doHeaderIds).stream()
                .collect(Collectors.toMap(DoHeaderDTO::getId, Function.identity()));

        Map<Long, ItemWarehouseAllocation> doHolds = loadAllocationsByTransaction(context, sources.keySet(), AllocationType.DO);
        Map<Long, ItemWarehouseAllocation> soHolds = loadAllocationsByTransaction(context, soIds, AllocationType.SO);
        Map<Long, ItemWarehouseAllocation> ownHolds = posting
                ? loadAllocationsByTransaction(context, lineIds, AllocationType.GI) : Map.of();
        for (ItemWarehouseAllocation hold : doHolds.values()) {
            warehouseIds.add(hold.getWarehouseId());
            if (hold.getLocationId() != null) {
                locationIds.add(hold.getLocationId());
            }
        }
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
        if (!sources.isEmpty()) {
            List<RefUsage> existingUsages = refUsageRepo.findByCompanyIdAndSourceTypeAndSourceLineIdInAndStateNot(
                    context.getCompanyId(), ApplicationConstants.TransactionType.DO.getValue(), sources.keySet(),
                    ApplicationConstants.AllocationState.CANCELLED.name());
            for (RefUsage u : existingUsages) {
                // Case 16: Khóa Luồng (Flow Lock)
                if ("INV-PICKING".equalsIgnoreCase(u.getTargetType())) {
                    DoTransactionDTO src = sources.get(u.getSourceLineId());
                    String doCode = src != null ? src.getHeaderCode() : u.getSourceHeaderCode();
                    String lineCode = src != null ? src.getCode() : String.valueOf(u.getSourceLineId());
                    throw new BusinessException(ValidationCode.gi_so_do_invalid,
                            String.format("Dòng Đơn giao hàng %s (%s) đã được phân bổ thực hiện theo luồng Lấy hàng (Picking), không thể xuất kho trực tiếp!", doCode, lineCode));
                }
                if (!Objects.equals(u.getTargetHeaderCode(), header.getCode())) {
                    used.merge(u.getSourceLineId(), safe(u.getQuantity()), BigDecimal::add);
                }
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
            // Giữ guard cặp DO–SO khi ghép quy tắc isKeepStock mới từ beta.
            boolean linkedSo = source.getRefId() != null || isNotBlank(source.getRefHeaderCode())
                    || isNotBlank(source.getRefCode());
            if (linkedSo) {
                SoHeaderDTO order = orders.get(source.getRefHeaderCode());
                if (order == null || source.getRefId() == null
                        || !Objects.equals(order.getStatus(), ApplicationConstants.STATUS_APPROVED)) {
                    throw new BusinessException(ValidationCode.gi_so_so_invalid, item.getCode(), item.getName(),
                            source.getHeaderCode(), displayOrPlaceholder(source.getRefHeaderCode()));
                }
            }
            DoHeaderDTO doHeader = doHeaders.get(source.getHeaderId());
            boolean isKeepStock = doHeader != null && Boolean.TRUE.equals(doHeader.getIsKeepStock());

            if (isKeepStock) {
                // DO có giữ hàng: Tìm bản ghi giữ hàng của DO (ưu tiên doHolds, fallback soHolds)
                ItemWarehouseAllocation hold = doHolds.get(source.getId());
                if (hold == null && source.getRefId() != null) {
                    hold = soHolds.get(source.getRefId());
                }
                if (hold == null) {
                    throw new BusinessException(ValidationCode.gi_so_hold_missing,
                            header.getCode(), item.getCode(), item.getName(), source.getHeaderCode(),
                            displayOrPlaceholder(source.getRefHeaderCode()), warehouse, quantity, item.getUnit());
                }

                SoHeaderDTO sourceOrder = orders.get(source.getRefHeaderCode());
                boolean validParent = AllocationType.DO.getValue().equals(hold.getType())
                        && Objects.equals(hold.getHeaderId(), source.getHeaderId())
                        || AllocationType.SO.getValue().equals(hold.getType()) && sourceOrder != null
                        && Objects.equals(hold.getHeaderId(), sourceOrder.getId());
                boolean valid = validParent && Objects.equals(hold.getItemId(), item.getId())
                        && Objects.equals(hold.getSiteId(), line.siteId())
                        && Objects.equals(hold.getWarehouseId(), line.warehouseId())
                        && hold.getLocationId() == null
                        && Objects.equals(hold.getItemWarehouseId(), stock.getId())
                        && (active(hold) || (posting && AllocationState.RELEASED.name().equals(hold.getState())))
                        && (!posting || Objects.equals(own.getRefId(), hold.getId()));

                BigDecimal holdRequested = requestedByHold.merge(hold.getId(), quantity, BigDecimal::add);
                BigDecimal heldRemaining = safe(hold.getRemainingQuantity());
                if (posting && own != null) {
                    heldRemaining = heldRemaining.add(safe(own.getRemainingQuantity()));
                }
                if (!valid || (!posting && holdRequested.compareTo(heldRemaining) > 0)
                        || (posting && holdRequested.compareTo(safe(hold.getExecutedQuantity())) > 0)) {
                    throw new BusinessException(ValidationCode.gi_so_hold_invalid, item.getCode(), item.getName(),
                            source.getHeaderCode(), displayOrPlaceholder(source.getRefHeaderCode()), warehouse, location,
                            mdWarehouseLabel(warehouseNames.get(hold.getWarehouseId())),
                            mdLocationLabel(hold.getLocationId(), locationNames),
                            heldRemaining,
                            holdRequested, item.getUnit());
                }
                parents.put(line.id(), hold);
            } else {
                // DO không giữ hàng: Xuất từ tồn tự do available
                if (posting && own != null && own.getRefId() != null) {
                    throw new BusinessException(ValidationCode.gi_so_policy_mismatch, item.getCode(), item.getName(),
                            source.getHeaderCode(), "—");
                }
            }

            // Nháp tách nhu cầu từ giữ DO và từ available; ghi sổ cộng lại duy nhất giữ hiện tại của GI này.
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

        List<RefUsageSoDTO> ownUsages = usageRequests.stream()
                .filter(usage -> Objects.equals(usage.getTargetCode(), header.getCode())).toList();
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

    public void recordDoPickingUsage(RequestContext context, WmsTask task, List<WmsTaskLine> lines) {
        if (task == null || CollectionUtils.isEmpty(lines)) {
            return;
        }
        List<WmsTaskLine> doLines = lines.stream()
                .filter(l -> "DO".equalsIgnoreCase(l.getRefType())
                        || ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(l.getRefType()))
                .filter(l -> l.getRefLineId() != null || l.getRefId() != null)
                .toList();
        if (doLines.isEmpty()) {
            return;
        }

        Set<Long> itemIds = doLines.stream()
                .map(WmsTaskLine::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ItemDTO> itemMap = !itemIds.isEmpty()
                ? mdItemExchangeService.loadMdItemsWithExchanges(context, itemIds)
                : Map.of();

        Instant now = Instant.now();
        String user = context.getRequester() != null ? context.getRequester() : "system";
        List<RefUsage> toSave = new ArrayList<>();
        for (WmsTaskLine line : doLines) {
            Long sourceLineId = line.getRefLineId() != null ? line.getRefLineId() : line.getRefId();
            ItemDTO item = line.getItemId() != null ? itemMap.get(line.getItemId()) : null;
            String code = item != null && StringUtils.isNotBlank(item.getCode())
                    ? item.getCode()
                    : (line.getItemId() != null ? String.valueOf(line.getItemId()) : "");
            toSave.add(RefUsage.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .sourceType(ApplicationConstants.TransactionType.DO.getValue())
                    .sourceHeaderCode(line.getRefHeaderCode() != null ? line.getRefHeaderCode() : "")
                    .sourceLineId(sourceLineId)
                    .targetType("INV-PICKING")
                    .targetHeaderCode(task.getCode())
                    .targetLineId(line.getId() != null ? line.getId() : sourceLineId)
                    .itemCode(code)
                    .quantity(line.getQuantity())
                    .state(ApplicationConstants.AllocationState.HOLD.name())
                    .createDate(now)
                    .createBy(user)
                    .modifiedDate(now)
                    .updateBy(user)
                    .build());
        }
        refUsageRepo.saveAll(toSave);
    }

    public void cancelDoPickingUsage(RequestContext context, String taskCode) {
        if (StringUtils.isBlank(taskCode)) {
            return;
        }
        List<RefUsage> usages = refUsageRepo.findByCompanyIdAndTargetTypeAndTargetHeaderCodeAndStateNot(
                context.getCompanyId(), "INV-PICKING", taskCode,
                ApplicationConstants.AllocationState.CANCELLED.name());
        if (!usages.isEmpty()) {
            Instant now = Instant.now();
            String user = context.getRequester() != null ? context.getRequester() : "system";
            for (RefUsage u : usages) {
                u.setState(ApplicationConstants.AllocationState.CANCELLED.name());
                u.setModifiedDate(now);
                u.setUpdateBy(user);
            }
            refUsageRepo.saveAll(usages);
        }
    }

    /**
     * Giai doan 3: Khi phe duyet phieu GI keo tu Picking Task co goc tu DO,
     * truy vet dong TaskLine de lay DO code va doTransactionId, giai phong allocation cua DO
     * va chuyen trang thai inv_ref_usage sang EXECUTED.
     */
    public void recordApprovedPickingDoUsage(RequestContext context, InvHeaderDTO headerDTO) {
        if (headerDTO == null || headerDTO.getId() == null) {
            return;
        }
        com.xdp.inv.wms.operation.repository.WmsTaskLineRepo taskLineRepo = wmsTaskLineRepoProvider.getIfAvailable();
        if (taskLineRepo == null) {
            return;
        }

        List<InvTransaction> giTrans;
        try (Stream<InvTransaction> s = transactions.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerDTO.getId())) {
            giTrans = s.filter(t -> t.getStatus() != null && t.getStatus() != 0).toList();
        }
        if (giTrans.isEmpty()) {
            return;
        }

        Set<Long> taskLineIds = giTrans.stream()
                .map(InvTransaction::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (taskLineIds.isEmpty()) {
            return;
        }

        Map<Long, com.xdp.inv.wms.operation.model.WmsTaskLine> taskLines = taskLineRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), taskLineIds).stream()
                .collect(Collectors.toMap(com.xdp.inv.wms.operation.model.WmsTaskLine::getId, Function.identity()));

        List<RefUsageSoDTO> usages = new ArrayList<>();
        Set<String> affectedTaskCodes = new HashSet<>();

        for (InvTransaction tran : giTrans) {
            if (tran.getRefId() == null) {
                continue;
            }
            com.xdp.inv.wms.operation.model.WmsTaskLine taskLine = taskLines.get(tran.getRefId());
            if (taskLine == null) {
                continue;
            }

            boolean isDoOrigin = "DO".equalsIgnoreCase(taskLine.getRefType())
                    || ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(taskLine.getRefType());
            if (!isDoOrigin) {
                continue;
            }

            Long doTransactionId = taskLine.getRefLineId() != null ? taskLine.getRefLineId() : taskLine.getRefId();
            String doCode = taskLine.getRefHeaderCode();
            if (doTransactionId == null) {
                continue;
            }

            if (taskLine.getRefHeaderCode() != null) {
                affectedTaskCodes.add(taskLine.getRefHeaderCode());
            }

            usages.add(RefUsageSoDTO.builder()
                    .sourceCode(doCode)
                    .sourceTransId(doTransactionId)
                    .targetCode(headerDTO.getCode())
                    .targetTransId(tran.getId())
                    .targetItemCode(tran.getCode())
                    .quantity(tran.getQuantity())
                    .build());
        }

        if (usages.isEmpty()) {
            return;
        }

        recordApprovedDoUsage(context, new DoIssuePlan(Map.of(), Map.of(), usages));

        Set<Long> doTransIds = usages.stream().map(RefUsageSoDTO::getSourceTransId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (!doTransIds.isEmpty()) {
            List<RefUsage> taskUsages = refUsageRepo.findByCompanyIdAndSourceTypeAndSourceLineIdInAndStateNot(
                    context.getCompanyId(), ApplicationConstants.TransactionType.DO.getValue(), doTransIds,
                    ApplicationConstants.AllocationState.CANCELLED.name());
            List<RefUsage> toUpdate = taskUsages.stream()
                    .filter(u -> "INV-PICKING".equalsIgnoreCase(u.getTargetType()))
                    .filter(u -> taskLineIds.contains(u.getTargetLineId()) || doTransIds.contains(u.getSourceLineId()))
                    .toList();
            if (!toUpdate.isEmpty()) {
                Instant now = Instant.now();
                String user = context.getRequester() != null ? context.getRequester() : "system";
                for (RefUsage u : toUpdate) {
                    u.setState(ApplicationConstants.AllocationState.EXECUTED.name());
                    u.setModifiedDate(now);
                    u.setUpdateBy(user);
                }
                refUsageRepo.saveAll(toUpdate);
            }
        }
    }
}
