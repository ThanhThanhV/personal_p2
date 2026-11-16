package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.dto.report.request.TransactionRequest;
import com.xdp.inv.dto.report.response.InvHeaderResponse;
import com.xdp.inv.dto.report.response.TransactionResponse;
import com.xdp.inv.dto.request.FullDataRequest;
import com.xdp.inv.dto.response.InputItemsResponse;
import com.xdp.inv.dto.response.InputReportsByAccountResponse;
import com.xdp.inv.dto.response.InputWarehouseResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.utils.DateUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BinaryOperator;
import java.util.stream.Collector;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseInventoryService {

    private final MdInventoryCatalog mdCatalog;
    private final InvHeaderRepo invHeaderRepo;

    private final UnitSharedService unitSharedService;

    private final ConfigService configService;
    private final InventoryReportService inventoryReportService;

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Transactional(readOnly = true)
    public List<TransactionResponse> report(Long companyId, InventoryReportFilter search) {
        if (search.getReportMonth() == null) {
            search.setReportMonth(LocalDate.now().withDayOfYear(1));
        }
        LocalDate startDate = search.getReportMonth();
        // 1. Load tất cả giao dịch
        List<TransactionRequest> all = loadAll(companyId);
        // 2. Tách giao dịch trước kỳ và trong kỳ
        List<TransactionRequest> before = all.stream()
                .filter(t -> t.getTransDate().toLocalDate().isBefore(startDate))
                .toList();
        List<TransactionRequest> during = all.stream()
                .filter(t -> !t.getTransDate().toLocalDate().isBefore(startDate))
                .toList();

        log.info("Giao dịch trước kỳ: {}, trong kỳ: {}", before.size(), during.size());

        // 3. Tính tồn đầu kỳ theo (item, site, warehouse)
        Map<Key, TonDau> tonDauMap = before.stream()
                .collect(Collectors.groupingBy(
                        t -> new Key(t.getItemId(), t.getSiteId(), t.getWarehouseId()),
                        TonDau.collector()
                ));

        // 4. Tính trong kỳ theo (item, site, warehouse, thời điểm giao dịch) - giống SQL group theo trans_date
        Map<GroupKey, TrongKy> trongKyMap = during.stream()
                .collect(Collectors.groupingBy(
                        t -> new GroupKey(
                                t.getItemId(),
                                t.getSiteId(),
                                t.getWarehouseId(),
                                t.getTransDate() // group theo LocalDateTime (từng giao dịch riêng)
                        ),
                        TrongKy.collector()
                ));

        log.info("Số dòng trong kỳ (sau group theo thời điểm giao dịch): {}", trongKyMap.size());

        // 5. Load master data
        Set<Long> itemIds = trongKyMap.keySet().stream().map(GroupKey::itemId).collect(Collectors.toSet());
        Set<Long> siteIds = trongKyMap.keySet().stream().map(GroupKey::siteId).collect(Collectors.toSet());
        Set<Long> warehouseIds = trongKyMap.keySet().stream().map(GroupKey::warehouseId).collect(Collectors.toSet());
        MasterData md = loadMasterData(companyId, itemIds, siteIds, warehouseIds);

        // 6. Xây dựng danh sách chi tiết (giống bảng trong_ky join với ton_dau)
        List<TransactionResponse> details = new ArrayList<>();
        int exScale = configService.getExScale(companyId);
        for (Map.Entry<GroupKey, TrongKy> entry : trongKyMap.entrySet()) {
            GroupKey gk = entry.getKey();
            TrongKy tk = entry.getValue();
            TonDau td = tonDauMap.getOrDefault(new Key(gk.itemId(), gk.siteId(), gk.warehouseId()), new TonDau());

            // Tính tồn đầu kỳ theo công thức SQL
            BigDecimal slTonDau = td.slNhapDk.subtract(td.slXuatDk)
                    .add(td.slDcTangDk).subtract(td.slDcGiamDk)
                    .subtract(td.slDcTuDk).add(td.slDcDenDk)
                    .subtract(td.slTachGiamDk).add(td.slTachTangDk)
                    .subtract(td.slGopGiamDk).add(td.slGopTangDk);

            // Tính nhập trong kỳ (các giao dịch tăng)
            BigDecimal slNhapTk = tk.slNhapTk.add(tk.slDcTangTk).add(tk.slDcDenTk)
                    .add(tk.slTachTangTk).add(tk.slGopTangTk);

            // Tính xuất trong kỳ (các giao dịch giảm)
            BigDecimal slXuatTk = tk.slXuatTk.add(tk.slDcGiamTk).add(tk.slDcTuTk)
                    .add(tk.slTachGiamTk).add(tk.slGopGiamTk);

            // Tồn cuối kỳ
            BigDecimal slTonCuoi = slTonDau.add(slNhapTk).subtract(slXuatTk);

            // Lấy thông tin master
            ItemDTO item = md.items().get(gk.itemId());
            SiteDTO site = md.sites().get(gk.siteId());
            WarehouseDTO wh = md.warehouses().get(gk.warehouseId());
            String unitName = item != null ? md.units().get(item.getUnit()) : null;
            String itemGroup = item != null && item.getGoodsGroupId() != null ? md.categories().get(item.getGoodsGroupId()) : null;
            String itemType = item != null && item.getGoodsTypeId() != null ? md.categories().get(item.getGoodsTypeId()) : null;
            // period lấy theo tháng từ ngày giao dịch (giống to_char)
            String periodMonth = gk.transDateTime().getYear() + "-" + String.format("%02d", gk.transDateTime().getMonthValue());

            details.add(new TransactionResponse(
                    item != null ? item.getCode() : null,
                    item != null ? item.getName() : null,
                    unitName,
                    itemGroup,
                    itemType,
                    site != null ? site.getCode() : null,
                    site != null ? site.getName() : null,
                    wh != null ? wh.getCode() : null,
                    wh != null ? wh.getName() : null,
                    periodMonth,
                    ConfigUtils.scale(slTonDau, exScale),
                    ConfigUtils.scale(slNhapTk, exScale),
                    ConfigUtils.scale(slXuatTk, exScale),
                    ConfigUtils.scale(slTonCuoi, exScale)
            ));
        }

        log.info("Số dòng chi tiết (trước gộp): {}", details.size());

        // 7. Gom nhóm theo item_code, item_name, unit_name, warehouse_name (giống SQL)
        Map<String, TransactionResponse> grouped = new LinkedHashMap<>();
        BinaryOperator<TransactionResponse> merge = (old, neu) -> {
            old.setOpeningStock(old.getOpeningStock().add(neu.getOpeningStock()));
            old.setInboundDuringPeriod(old.getInboundDuringPeriod().add(neu.getInboundDuringPeriod()));
            BigDecimal newOutbound = old.getOutboundDuringPeriod().add(neu.getOutboundDuringPeriod());
            old.setOutboundDuringPeriod(newOutbound.abs());
            old.setEndingInventory(old.getInboundDuringPeriod().subtract(old.getOutboundDuringPeriod()));
            return old;
        };

        for (TransactionResponse d : details) {
            String key = d.getItemCode() + "|" + d.getItemName() + "|" + d.getUnitName() + "|" + d.getWarehouseName();
            grouped.merge(key, d, merge);
        }

        List<TransactionResponse> result = new ArrayList<>(grouped.values());
        result.sort((a, b) -> b.getOpeningStock().compareTo(a.getOpeningStock()));

        log.info("Số dòng sau gộp: {}", result.size());
        return result;
    }

    // ===================== INVENTORY STATUS V2 =====================

    @Transactional(readOnly = true)
    public List<TransactionResponse> reportV2(Long companyId, InventoryReportFilter search) {
        List<Long> warehouseIds = resolveWarehouseCodes(companyId, search.getWarehouseCodes());
        List<Long> itemIds = resolveItemCodes(companyId, search.getItemCodes());

        // Giữ nguyên phạm vi lọc khi mã không tồn tại bên MD.
        if (search.getItemCodes() != null && !search.getItemCodes().isEmpty() && itemIds.isEmpty()
                ||
                search.getWarehouseCodes() != null && !search.getWarehouseCodes().isEmpty() && warehouseIds.isEmpty()) {
            return Collections.emptyList();
        }

        // Dùng startDate / endDate (Instant) trực tiếp thay vì periods
        Instant startInstant = search.getStartDate();
        Instant endInstant = search.getEndDate();

        if (startInstant == null && endInstant == null) return Collections.emptyList();

        InventoryReportFilter filter = buildReportFilter(search, itemIds, warehouseIds, startInstant, endInstant);
        List<FullDataRequest> fullDataList = new ArrayList<>(inventoryReportService.computeFullData(companyId, filter));

        enrichCodes(companyId, fullDataList);
        return aggregateToTransactionResponse(fullDataList);
    }

    private void enrichCodes(Long companyId, List<FullDataRequest> list) {
        Map<Long, String> warehouseCodeMap = mdCatalog.allWarehouses(RequestContext.of(companyId, "system")).stream()
                .collect(Collectors.toMap(WarehouseDTO::getId, WarehouseDTO::getCode, (a, b) -> a));
        Map<Long, String> siteCodeMap = mdCatalog.allSites(RequestContext.of(companyId, "system")).stream()
                .collect(Collectors.toMap(SiteDTO::getId, SiteDTO::getCode, (a, b) -> a));
        for (FullDataRequest d : list) {
            if (d.getWarehouseId() != null) d.setWarehouseCode(warehouseCodeMap.get(d.getWarehouseId()));
            if (d.getSiteId() != null) d.setSiteCode(siteCodeMap.get(d.getSiteId()));
        }
    }

    private List<Long> resolveWarehouseCodes(Long companyId, List<String> codes) {
        if (codes == null || codes.isEmpty()) return Collections.emptyList();
        try (Stream<WarehouseDTO> stream = mdCatalog.warehousesByCodes(RequestContext.of(companyId, "system"), new HashSet<>(codes)).values().stream()) {
            return stream.map(WarehouseDTO::getId).collect(Collectors.toList());
        }
    }

    private List<Long> resolveItemCodes(Long companyId, List<String> codes) {
        if (codes == null || codes.isEmpty()) return Collections.emptyList();
        return mdCatalog.itemsByCodes(RequestContext.of(companyId, "system"), new HashSet<>(codes)).values()
                .stream().map(ItemDTO::getId).collect(Collectors.toList());
    }

    private InventoryReportFilter buildReportFilter(InventoryReportFilter search,
                                                    List<Long> itemIds,
                                                    List<Long> warehouseIds,
                                                    Instant startDate,
                                                    Instant endDate) {
        InventoryReportFilter filter = new InventoryReportFilter();
        filter.setItemIdList(itemIds.isEmpty() ? null : itemIds);
        filter.setWarehouseIdList(warehouseIds.isEmpty() ? null : warehouseIds);
        filter.setStartDate(startDate);
        filter.setEndDate(endDate);
        return filter;
    }

    private List<TransactionResponse> aggregateToTransactionResponse(List<FullDataRequest> fullDataList) {
        Map<String, TransactionResponse> grouped = new LinkedHashMap<>();
        for (FullDataRequest d : fullDataList) {
            String key = d.getItemCode() + "|" + d.getUnitName() + "|" + d.getWarehouseCode() + "|" + d.getPeriod();
            grouped.merge(key, mapFullDataToResponse(d), (old, neu) -> {
                old.setOpeningStock(old.getOpeningStock().add(neu.getOpeningStock()));
                old.setInboundDuringPeriod(old.getInboundDuringPeriod().add(neu.getInboundDuringPeriod()));
                old.setOutboundDuringPeriod(old.getOutboundDuringPeriod().add(neu.getOutboundDuringPeriod()));
                old.setEndingInventory(old.getOpeningStock()
                        .add(old.getInboundDuringPeriod())
                        .subtract(old.getOutboundDuringPeriod()));
                return old;
            });
        }
        return new ArrayList<>(grouped.values());
    }

    private TransactionResponse mapFullDataToResponse(FullDataRequest d) {
        TransactionResponse r = new TransactionResponse();
        r.setItemCode(d.getItemCode());
        r.setItemName(d.getItemName());
        r.setUnitName(d.getUnitName());
        r.setItemGroup(d.getItemGroup());
        r.setItemType(d.getItemType());
        r.setSiteCode(d.getSiteCode());
        r.setSiteName(d.getSiteName());
        r.setWarehouseCode(d.getWarehouseCode());
        r.setWarehouseName(d.getWarehouseName());
        r.setPeriod(d.getPeriod());
        r.setOpeningStock(d.getSlTonDau() != null ? d.getSlTonDau() : ZERO);
        r.setInboundDuringPeriod(d.getSlNhapTk() != null ? d.getSlNhapTk() : ZERO);
        r.setOutboundDuringPeriod(d.getSlXuatTk() != null ? d.getSlXuatTk() : ZERO);
        r.setEndingInventory(d.getSlTonCuoi() != null ? d.getSlTonCuoi() : ZERO);
        return r;
    }

    // ===================== LOAD GIAO DỊCH =====================

    private List<TransactionRequest> loadAll(Long companyId) {
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(RequestContext.of(companyId, "system"),
                invHeaderRepo.findLegacyReportDimensions(companyId));
        Set<Long> averageItemIds = mdCatalog.averageCostItemIds(references.getItems().values());
        Set<Long> otherItemIds = mdCatalog.otherCostItemIds(references.getItems().values());
        return Stream.of(
                        invHeaderRepo.loadInbound(companyId),
                        invHeaderRepo.loadOutboundAlert(companyId, averageItemIds),
                        invHeaderRepo.loadOtherOutbound(companyId, otherItemIds),
                        invHeaderRepo.loadAdjustment(companyId),
                        invHeaderRepo.loadTransfer(companyId),
                        invHeaderRepo.loadLotSplit(companyId),
                        invHeaderRepo.loadStockTakeAdjustment(companyId),
                        invHeaderRepo.loadTransferMerge(companyId)
                )
                .flatMap(List::stream)
                .map(this::mapToTransactionRequest)
                .collect(Collectors.toList());
    }

    private TransactionRequest mapToTransactionRequest(InvHeaderResponse response) {
        return TransactionRequest.convertDTO(response);
    }

    // ===================== MASTER DATA =====================

    private MasterData loadMasterData(Long companyId,
                                      Set<Long> itemIds,
                                      Set<Long> siteIds,
                                      Set<Long> warehouseIds) {
        Map<Long, ItemDTO> items = mdCatalog.itemsByIds(RequestContext.of(companyId, "system"), itemIds).values()
                .stream().collect(Collectors.toMap(ItemDTO::getId, i -> i, (a, b) -> a));

        Map<Long, SiteDTO> sites = mdCatalog.sitesByIds(RequestContext.of(companyId, "system"), siteIds).values()
                .stream().collect(Collectors.toMap(SiteDTO::getId, s -> s, (a, b) -> a));

        Map<Long, WarehouseDTO> warehouses =
                mdCatalog.warehousesByIds(RequestContext.of(companyId, "system"), warehouseIds).values()
                        .stream().collect(Collectors.toMap(WarehouseDTO::getId, w -> w, (a, b) -> a));

        List<UnitInfo> unitInfos = unitSharedService.getAllUnitInfoByCompany(companyId, null, 1);
        Map<String, String> units = unitInfos.stream()
                .collect(Collectors.toMap(
                        UnitInfo::getCode,
                        UnitInfo::getName,
                        (existing, replacement) -> existing // giữ cái cũ
                ));

        // Lấy danh mục nhóm hàng và loại hàng
        Set<Long> categoryIds = new HashSet<>();
        items.values().forEach(i -> {
            if (i.getGoodsGroupId() != null) categoryIds.add(i.getGoodsGroupId());
            if (i.getGoodsTypeId() != null) categoryIds.add(i.getGoodsTypeId());
        });
        Map<Long, String> categories =
                mdCatalog.categoriesByIds(RequestContext.of(companyId, "system"), categoryIds).values()
                        .stream().collect(Collectors.toMap(CategoryDetailsDTO::getId, CategoryDetailsDTO::getName));

        return new MasterData(items, sites, warehouses, units, categories);
    }

    // ===================== LỚP DỮ LIỆU TRUNG GIAN =====================

    record Key(Long itemId, Long siteId, Long warehouseId) {
    }

    record GroupKey(Long itemId, Long siteId, Long warehouseId, LocalDateTime transDateTime) {
    }

    static class TonDau {
        BigDecimal slNhapDk = ZERO;
        BigDecimal slXuatDk = ZERO;
        BigDecimal slDcTangDk = ZERO;
        BigDecimal slDcGiamDk = ZERO;
        BigDecimal slDcTuDk = ZERO;
        BigDecimal slDcDenDk = ZERO;
        BigDecimal slTachGiamDk = ZERO;
        BigDecimal slTachTangDk = ZERO;
        BigDecimal slGopGiamDk = ZERO;
        BigDecimal slGopTangDk = ZERO;

        void add(TransactionRequest t) {
            String loai = t.getTransactionType();
            BigDecimal qty = t.getQuantity();
            switch (loai) {
                case "Nhập hàng":
                    slNhapDk = slNhapDk.add(qty);
                    break;
                case "Xuất hàng":
                    slXuatDk = slXuatDk.add(qty);
                    break;
                case "Điều chỉnh tăng":
                    slDcTangDk = slDcTangDk.add(qty);
                    break;
                case "Điều chỉnh giảm":
                    slDcGiamDk = slDcGiamDk.add(qty);
                    break;
                case "Điều chuyển từ":
                    slDcTuDk = slDcTuDk.add(qty);
                    break;
                case "Điều chuyển đến":
                    slDcDenDk = slDcDenDk.add(qty);
                    break;
                case "Tách lô giảm":
                    slTachGiamDk = slTachGiamDk.add(qty);
                    break;
                case "Lô tách mới":
                    slTachTangDk = slTachTangDk.add(qty);
                    break;
                case "Gộp lô giảm":
                    slGopGiamDk = slGopGiamDk.add(qty);
                    break;
                case "Gộp lô tăng":
                    slGopTangDk = slGopTangDk.add(qty);
                    break;
                default:
                    log.warn("Loại giao dịch không xác định: {}", loai);
            }
        }

        void merge(TonDau other) {
            slNhapDk = slNhapDk.add(other.slNhapDk);
            slXuatDk = slXuatDk.add(other.slXuatDk);
            slDcTangDk = slDcTangDk.add(other.slDcTangDk);
            slDcGiamDk = slDcGiamDk.add(other.slDcGiamDk);
            slDcTuDk = slDcTuDk.add(other.slDcTuDk);
            slDcDenDk = slDcDenDk.add(other.slDcDenDk);
            slTachGiamDk = slTachGiamDk.add(other.slTachGiamDk);
            slTachTangDk = slTachTangDk.add(other.slTachTangDk);
            slGopGiamDk = slGopGiamDk.add(other.slGopGiamDk);
            slGopTangDk = slGopTangDk.add(other.slGopTangDk);
        }

        static Collector<TransactionRequest, ?, TonDau> collector() {
            return Collector.of(TonDau::new,
                    TonDau::add,
                    (a, b) -> {
                        a.merge(b);
                        return a;
                    });
        }
    }

    static class TrongKy {
        BigDecimal slNhapTk = ZERO;
        BigDecimal slXuatTk = ZERO;
        BigDecimal slDcTangTk = ZERO;
        BigDecimal slDcGiamTk = ZERO;
        BigDecimal slDcTuTk = ZERO;
        BigDecimal slDcDenTk = ZERO;
        BigDecimal slTachGiamTk = ZERO;
        BigDecimal slTachTangTk = ZERO;
        BigDecimal slGopGiamTk = ZERO;
        BigDecimal slGopTangTk = ZERO;

        void add(TransactionRequest t) {
            String loai = t.getTransactionType();
            BigDecimal qty = (t.getQuantity() != null) ? t.getQuantity() : ZERO;
            switch (loai) {
                case "Nhập hàng":
                    slNhapTk = slNhapTk.add(qty);
                    break;
                case "Xuất hàng":
                    slXuatTk = slXuatTk.add(qty);
                    break;
                case "Điều chỉnh tăng":
                    slDcTangTk = slDcTangTk.add(qty);
                    break;
                case "Điều chỉnh giảm":
                    slDcGiamTk = slDcGiamTk.add(qty);
                    break;
                case "Điều chuyển từ":
                    slDcTuTk = slDcTuTk.add(qty);
                    break;
                case "Điều chuyển đến":
                    slDcDenTk = slDcDenTk.add(qty);
                    break;
                case "Tách lô giảm":
                    slTachGiamTk = slTachGiamTk.add(qty);
                    break;
                case "Lô tách mới":
                    slTachTangTk = slTachTangTk.add(qty);
                    break;
                case "Gộp lô giảm":
                    slGopGiamTk = slGopGiamTk.add(qty);
                    break;
                case "Gộp lô tăng":
                    slGopTangTk = slGopTangTk.add(qty);
                    break;
                default:
                    log.warn("Loại giao dịch không xác định: {}", loai);
            }
        }

        void merge(TrongKy other) {
            slNhapTk = slNhapTk.add(other.slNhapTk);
            slXuatTk = slXuatTk.add(other.slXuatTk);
            slDcTangTk = slDcTangTk.add(other.slDcTangTk);
            slDcGiamTk = slDcGiamTk.add(other.slDcGiamTk);
            slDcTuTk = slDcTuTk.add(other.slDcTuTk);
            slDcDenTk = slDcDenTk.add(other.slDcDenTk);
            slTachGiamTk = slTachGiamTk.add(other.slTachGiamTk);
            slTachTangTk = slTachTangTk.add(other.slTachTangTk);
            slGopGiamTk = slGopGiamTk.add(other.slGopGiamTk);
            slGopTangTk = slGopTangTk.add(other.slGopTangTk);
        }

        static Collector<TransactionRequest, ?, TrongKy> collector() {
            return Collector.of(TrongKy::new,
                    TrongKy::add,
                    (a, b) -> {
                        a.merge(b);
                        return a;
                    });
        }
    }

    record MasterData(
            Map<Long, ItemDTO> items,
            Map<Long, SiteDTO> sites,
            Map<Long, WarehouseDTO> warehouses,
            Map<String, String> units,
            Map<Long, String> categories
    ) {
    }

    @Transactional(readOnly = true)
    public List<InputReportsByAccountResponse> reportByAccount(Long companyId, InventoryReportFilter search) {
        LocalDateTime now = LocalDateTime.now();
        List<String> itemCodesFilter = search.getItemCodes();
        Set<Long> itemIdsFilter = null;
        if (itemCodesFilter != null && !itemCodesFilter.isEmpty()) {
            itemIdsFilter =
                    mdCatalog.itemsByCodes(RequestContext.of(companyId, "system"), new HashSet<>(itemCodesFilter))
                            .values()
                            .stream().map(ItemDTO::getId).collect(Collectors.toSet());
            if (itemIdsFilter.isEmpty()) {
                return Collections.emptyList();
            }
        }
        LocalDateTime fromDate = search.getFromDate() != null ? search.getFromDate() : DateUtils.startOfYear(now);
        LocalDateTime toDate = search.getToDate() != null ? search.getToDate() : DateUtils.endOfYear(now);
        Set<Long> itemIdsFilterFinal = itemIdsFilter;
        List<TransactionRequest> all = loadAll(companyId).stream()
                .filter(t -> itemIdsFilterFinal == null || itemIdsFilterFinal.isEmpty() || itemIdsFilterFinal.contains(t.getItemId()))
                .filter(t -> t.getTransDate() != null && !t.getTransDate().isAfter(toDate))
                .toList();

        Set<Long> itemIdsSet = all.stream()
                .map(TransactionRequest::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Long> warehouseIdsSet = all.stream()
                .map(TransactionRequest::getWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Long> siteIdsSet = all.stream()
                .map(TransactionRequest::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        MasterData masterData = loadMasterData(companyId, itemIdsSet, siteIdsSet, warehouseIdsSet);

        // ===== GROUP: account → warehouse → item =====
        Map<String, Map<Long, Map<Long, List<TransactionRequest>>>> grouped =
                all.stream().collect(Collectors.groupingBy(
                        t -> t.getDebit() == null ? "UNKNOWN" : t.getDebit(),
                        Collectors.groupingBy(
                                TransactionRequest::getWarehouseId,
                                Collectors.groupingBy(TransactionRequest::getItemId)
                        )
                ));

        List<InputReportsByAccountResponse> result = new ArrayList<>();

        for (var accEntry : grouped.entrySet()) {

            String debit = accEntry.getKey();
            Map<Long, Map<Long, List<TransactionRequest>>> warehouseMap = accEntry.getValue();

            InputReportsByAccountResponse accRes = new InputReportsByAccountResponse();
            accRes.setAccountId(debit);
            accRes.setAccountCode(debit);
            accRes.setAccountName("Tài khoản " + debit);

            List<InputWarehouseResponse> warehouseResponses = new ArrayList<>();

            for (var whEntry : warehouseMap.entrySet()) {

                Long warehouseId = whEntry.getKey();
                Map<Long, List<TransactionRequest>> itemMap = whEntry.getValue();

                InputWarehouseResponse whRes = new InputWarehouseResponse();
                WarehouseDTO wh = masterData.warehouses.get(warehouseId);
                if (wh != null) {
                    whRes.setWarehouseCode(wh.getCode());
                    whRes.setWarehouseName(wh.getName());
                }
                List<InputItemsResponse> itemResponses = new ArrayList<>();

                for (var itemEntry : itemMap.entrySet()) {

                    Long itemId = itemEntry.getKey();
                    List<TransactionRequest> trans = itemEntry.getValue();

                    List<TransactionRequest> before = trans.stream()
                            .filter(t -> t.getTransDate().isBefore(fromDate))
                            .toList();

                    List<TransactionRequest> during = trans.stream()
                            .filter(t -> !t.getTransDate().isBefore(fromDate)
                                    && !t.getTransDate().isAfter(toDate))
                            .toList();

                    TonDau td = before.stream().collect(TonDau.collector());
                    TrongKy tk = during.stream().collect(TrongKy.collector());

                    BigDecimal slTonDau = td.slNhapDk.subtract(td.slXuatDk)
                            .add(td.slDcTangDk).subtract(td.slDcGiamDk)
                            .subtract(td.slDcTuDk).add(td.slDcDenDk)
                            .subtract(td.slTachGiamDk).add(td.slTachTangDk)
                            .subtract(td.slGopGiamDk).add(td.slGopTangDk);

                    BigDecimal slNhap = tk.slNhapTk
                            .add(tk.slDcTangTk)
                            .add(tk.slDcDenTk)
                            .add(tk.slTachTangTk)
                            .add(tk.slGopTangTk);

                    BigDecimal slXuat = tk.slXuatTk
                            .add(tk.slDcGiamTk)
                            .add(tk.slDcTuTk)
                            .add(tk.slTachGiamTk)
                            .add(tk.slGopGiamTk);

                    BigDecimal slTonCuoi = slTonDau.add(slNhap).subtract(slXuat);

                    BigDecimal gtTonDau = calcAmount(before);
                    BigDecimal gtNhap = calcAmountIn(during);
                    BigDecimal gtXuat = calcAmountOut(during);
                    BigDecimal gtTonCuoi = gtTonDau.add(gtNhap).subtract(gtXuat);

                    InputItemsResponse itemRes = new InputItemsResponse();
                    ItemDTO item = masterData.items().get(itemId);
                    if (item != null) {
                        itemRes.setItemCode(item.getCode());
                        itemRes.setItemName(item.getName());
                        itemRes.setUnit(masterData.units().get(item.getUnit()));
                    }
                    itemRes.setSlTonDau(zero(slTonDau));
                    itemRes.setGtTonDau(zero(gtTonDau));
                    itemRes.setSlNhapTk(zero(slNhap));
                    itemRes.setGtNhapTk(zero(gtNhap));
                    itemRes.setSlXuatTk(zero(slXuat));
                    itemRes.setGtXuatTk(zero(gtXuat));
                    itemRes.setSlTonCuoi(zero(slTonCuoi));
                    itemRes.setGtTonCuoi(zero(gtTonCuoi));

                    itemResponses.add(itemRes);
                }

                whRes.setInputItems(itemResponses);
                warehouseResponses.add(whRes);
            }

            accRes.setInputWarehouses(warehouseResponses);
            result.add(accRes);
        }

        return result;
    }

    private BigDecimal calcAmount(List<TransactionRequest> list) {
        return list.stream()
                .map(t -> safe(t.getAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal calcAmountIn(List<TransactionRequest> list) {
        return list.stream()
                .filter(this::isTang)
                .map(t -> safe(t.getAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal calcAmountOut(List<TransactionRequest> list) {
        return list.stream()
                .filter(this::isGiam)
                .map(t -> safe(t.getAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    private boolean isTang(TransactionRequest t) {
        String loai = t.getTransactionType();
        return switch (loai) {
            case "Nhập hàng", "Điều chỉnh tăng", "Điều chuyển đến",
                    "Lô tách mới", "Gộp lô tăng" -> true;
            default -> false;
        };
    }

    private boolean isGiam(TransactionRequest t) {
        String loai = t.getTransactionType();
        return switch (loai) {
            case "Xuất hàng", "Điều chỉnh giảm", "Điều chuyển từ",
                    "Tách lô giảm", "Gộp lô giảm" -> true;
            default -> false;
        };
    }

    private BigDecimal zero(BigDecimal val) {
        return val == null ? BigDecimal.ZERO : val;
    }

    private BigDecimal safe(BigDecimal val) {
        return val == null ? BigDecimal.ZERO : val;
    }
}
