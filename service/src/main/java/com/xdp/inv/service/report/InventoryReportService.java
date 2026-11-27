package com.xdp.inv.service.report;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.report.response.InvHeaderResponse;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;

import com.xdp.inv.dto.filter.InvHeaderFilter;
import com.xdp.inv.dto.report.request.OpeningBalanceRequest;
import com.xdp.inv.dto.report.request.PeriodTransactionRequest;
import com.xdp.inv.dto.report.request.TransactionRequest;
import com.xdp.inv.dto.request.*;
import com.xdp.inv.dto.report.response.InventoryReportResponse;
import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Objects;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Shared calculation and master data for inventory-report-by-site and reports in com.xdp.inv.report.
 * Keep this service and its shared methods when removing deprecated report components.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryReportService {

    private final MdInventoryCatalog mdCatalog;


    private final InvHeaderRepo invHeaderRepo;


    private final UnitSharedService unitSharedService;

    private final ConfigService configService;
    private final ItemSiteHistoryRepo itemSiteHistoryRepo;
    private final ItemWarehouseHistoryRepo itemWarehouseHistoryRepo;


    record ItemSiteWarehouseKey(Long itemId, Long siteId, Long warehouseId) {
    }

    record PeriodKey(Long itemId, Long siteId, Long warehouseId) {
    }

    record ItemSiteKey(Long itemId, Long siteId) {
    }

    /**
     * @deprecated Legacy inventory report retained temporarily and scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    public List<InventoryReportResponse> report(Long companyId, InventoryReportFilter search) {
        long startTime = System.currentTimeMillis();
        log.info("Starting report generation for company: {}", companyId);

        // startDate mặc định là đầu năm hiện tại, endDate mặc định là thời điểm hiện tại (giống hành vi cũ)
        Instant startInstant = Optional.ofNullable(search.getStartDate())
                .orElseGet(() -> LocalDate.now().withDayOfYear(1).atStartOfDay(ZoneId.systemDefault()).toInstant());
        Instant endInstant = Optional.ofNullable(search.getEndDate())
                .orElseGet(Instant::now);

        InvHeaderFilter openingFilter = InvHeaderFilter.builder()
                .companyId(companyId)
                .itemIdList(search.getItemIdList())
                .itemNameList(search.getItemNameList())
                .siteIdList(search.getSiteIdList())
                .warehouseIdList(search.getWarehouseIdList())
                .startDate(null)
                .endDate(startInstant)
                .build();

        InvHeaderFilter periodFilter = InvHeaderFilter.builder()
                .companyId(companyId)
                .itemIdList(search.getItemIdList())
                .itemNameList(search.getItemNameList())
                .siteIdList(search.getSiteIdList())
                .warehouseIdList(search.getWarehouseIdList())
                .startDate(startInstant)
                .endDate(endInstant)
                .build();

        // Lọc theo startDate/endDate/mã hàng/kho ngay trong query để DB chỉ trả về đúng dữ liệu cần,
        // thay vì tải toàn bộ lịch sử giao dịch rồi lọc lại bằng stream ở tầng service.
        List<TransactionRequest> beforeStart = loadAllTransactionsByFilter(openingFilter);
        List<TransactionRequest> afterStart = loadAllTransactionsByFilter(periodFilter);

        log.info("Before start: {}, After start: {}", beforeStart.size(), afterStart.size());

        Map<ItemSiteWarehouseKey, OpeningBalanceRequest> openingMap = calculateOpeningBalance(beforeStart);
        Map<ItemSiteWarehouseKey, BigDecimal> openingOnHandMap = fetchOpeningOnHand(
                companyId,
                startInstant,
                search.getItemIdList(),
                search.getSiteIdList(),
                search.getWarehouseIdList()
        );
        Map<PeriodKey, PeriodTransactionRequest> periodMap = calculatePeriodTransactions(afterStart, openingMap);
        openingOnHandMap.keySet().forEach(key -> periodMap.computeIfAbsent(
                new PeriodKey(key.itemId(), key.siteId(), key.warehouseId()),
                ignored -> PeriodTransactionRequest.builder()
                        .itemId(key.itemId())
                        .siteId(key.siteId())
                        .warehouseId(key.warehouseId())
                        .build()
        ));

        Map<Long, String> siteNameMap = fetchSiteNameMap(companyId);
        Map<Long, String> warehouseNameMap = fetchWarehouseNameMap(companyId);
        Map<Long, ItemInfo> itemInfoMap = fetchItemInfoMap(companyId);
        Map<ItemSiteKey, BigDecimal> openingAverageCostMap = fetchOpeningAverageCosts(
                companyId, startInstant, search.getItemIdList(), search.getSiteIdList());

        List<FullDataRequest> fullDataList = buildFullData(periodMap, openingMap,
                itemInfoMap, siteNameMap, warehouseNameMap,
                openingOnHandMap, openingAverageCostMap, companyId);

        log.info("FullData size: {}", fullDataList.size());

        Map<String, InventoryReportResponse> reportMap = unpivotAndGroup(fullDataList);

        List<InventoryReportResponse> result = reportMap.values().stream()
                .sorted(Comparator.comparing(InventoryReportResponse::getItemTypeTotalValue).reversed())
                .collect(Collectors.toList());

        log.info("Total report generation time: {} ms", System.currentTimeMillis() - startTime);
        return result;
    }

    @Deprecated(forRemoval = true)
    public List<FullDataRequest> computeFullData(Long companyId, InventoryReportFilter search) {
        Instant startInstant = search.getStartDate() != null ? search.getStartDate() : Instant.EPOCH;
        Instant endInstant = search.getEndDate() != null ? search.getEndDate() : Instant.now();

        InvHeaderFilter openingFilter = InvHeaderFilter.builder()
                .companyId(companyId)
                .itemIdList(search.getItemIdList())
                .itemNameList(search.getItemNameList())
                .siteIdList(search.getSiteIdList())
                .warehouseIdList(search.getWarehouseIdList())
                .startDate(null)
                .endDate(startInstant)
                .build();

        InvHeaderFilter periodFilter = InvHeaderFilter.builder()
                .companyId(companyId)
                .itemIdList(search.getItemIdList())
                .itemNameList(search.getItemNameList())
                .siteIdList(search.getSiteIdList())
                .warehouseIdList(search.getWarehouseIdList())
                .startDate(startInstant)
                .endDate(endInstant)
                .build();

        List<TransactionRequest> beforeStart = loadAllTransactionsByFilter(openingFilter);
        List<TransactionRequest> afterStart = loadAllTransactionsByFilter(periodFilter);

        Map<ItemSiteWarehouseKey, OpeningBalanceRequest> openingMap = calculateOpeningBalance(beforeStart);
        Map<ItemSiteWarehouseKey, BigDecimal> openingOnHandMap = fetchOpeningOnHand(
                companyId, startInstant, search.getItemIdList(), search.getSiteIdList(), search.getWarehouseIdList());
        Map<PeriodKey, PeriodTransactionRequest> periodMap = calculatePeriodTransactions(afterStart, openingMap);
        openingOnHandMap.keySet().forEach(key -> periodMap.computeIfAbsent(
                new PeriodKey(key.itemId(), key.siteId(), key.warehouseId()),
                ignored -> PeriodTransactionRequest.builder()
                        .itemId(key.itemId()).siteId(key.siteId()).warehouseId(key.warehouseId()).build()
        ));

        Map<Long, String> siteNameMap = fetchSiteNameMap(companyId);
        Map<Long, String> warehouseNameMap = fetchWarehouseNameMap(companyId);
        Map<Long, ItemInfo> itemInfoMap = fetchItemInfoMap(companyId);
        Map<ItemSiteKey, BigDecimal> openingAverageCostMap = fetchOpeningAverageCosts(
                companyId, startInstant, search.getItemIdList(), search.getSiteIdList());

        return buildFullData(periodMap, openingMap, itemInfoMap, siteNameMap, warehouseNameMap,
                openingOnHandMap, openingAverageCostMap, companyId);
    }

    /**
     * Báo cáo tồn kho nhóm theo site.
     * Mỗi row ngoài = tổng của tất cả kho thuộc site đó (itemTypeTotalValue = sum),
     * danh sách kho con được đặt vào field warehouses.
     * @deprecated Legacy site report retained temporarily and scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    public List<InventoryReportResponse> reportBySite(Long companyId, InventoryReportFilter search) {
        List<InventoryReportResponse> flat = report(companyId, search);
        Set<String> stockItemCodes = mdCatalog.allItems(RequestContext.of(companyId, "system")).stream().filter(item -> Boolean.TRUE.equals(item.getStock())).toList().stream()
                .map(ItemDTO::getCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        flat.removeIf(row -> !stockItemCodes.contains(row.getItemCode()));
        reconcileClosingBalances(flat);

        // Group by tất cả field trừ warehouseName (để gom nhiều kho về 1 site-row)
        Map<String, List<InventoryReportResponse>> grouped = flat.stream()
                .collect(Collectors.groupingBy(r -> String.join("|",
                        nullToEmpty(r.getTransactionType()),
                        nullToEmpty(r.getNumberType()),
                        nullToEmpty(r.getSiteName()),
                        nullToEmpty(r.getItemCode()),
                        nullToEmpty(r.getItemName()),
                        nullToEmpty(r.getItemGroup()),
                        nullToEmpty(r.getItemType()),
                        nullToEmpty(r.getUnitName()),
                        nullToEmpty(r.getPeriod())
                )));

        List<InventoryReportResponse> result = new ArrayList<>();
        for (List<InventoryReportResponse> group : grouped.values()) {
            InventoryReportResponse first = group.get(0);
            BigDecimal total = group.stream()
                    .map(InventoryReportResponse::getItemTypeTotalValue)
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            InventoryReportResponse siteRow = InventoryReportResponse.builder()
                    .transactionType(first.getTransactionType())
                    .numberType(first.getNumberType())
                    .siteName(first.getSiteName())
                    .warehouseName(null)
                    .itemCode(first.getItemCode())
                    .itemName(first.getItemName())
                    .itemGroup(first.getItemGroup())
                    .itemType(first.getItemType())
                    .unitName(first.getUnitName())
                    .period(first.getPeriod())
                    .itemTypeTotalValue(total)
                    .warehouses(group)
                    .build();
            result.add(siteRow);
        }

        result.sort(Comparator.comparing(InventoryReportResponse::getItemTypeTotalValue,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return result;
    }

    private void reconcileClosingBalances(List<InventoryReportResponse> rows) {
        Map<String, List<InventoryReportResponse>> byWarehouse = rows.stream()
                .collect(Collectors.groupingBy(r -> String.join("|",
                        nullToEmpty(r.getNumberType()),
                        nullToEmpty(r.getSiteName()),
                        nullToEmpty(r.getWarehouseName()),
                        nullToEmpty(r.getItemCode()),
                        nullToEmpty(r.getItemName()),
                        nullToEmpty(r.getItemGroup()),
                        nullToEmpty(r.getItemType()),
                        nullToEmpty(r.getUnitName()),
                        nullToEmpty(r.getPeriod())
                )));

        for (List<InventoryReportResponse> group : byWarehouse.values()) {
            Map<String, InventoryReportResponse> byTransactionType = group.stream()
                    .collect(Collectors.toMap(
                            InventoryReportResponse::getTransactionType,
                            Function.identity(),
                            (existing, replacement) -> existing
                    ));

            InventoryReportResponse opening = byTransactionType.get("1 - Tồn đầu kỳ");
            InventoryReportResponse inbound = byTransactionType.get("2 - Nhập trong kỳ");
            InventoryReportResponse outbound = byTransactionType.get("2 - Xuất trong kỳ");
            InventoryReportResponse closing = byTransactionType.get("3 - Tồn cuối kỳ");

            if (opening != null && inbound != null && outbound != null && closing != null) {
                BigDecimal reconciledValue = valueOrZero(opening)
                        .add(valueOrZero(inbound))
                        .subtract(valueOrZero(outbound));
                closing.setItemTypeTotalValue(reconciledValue);
            }
        }

        // Reconciliation uses rounded display amounts and may recreate a +/-1 residual. Use
        // stable prefixes because localized labels may have different encodings at runtime.
        Map<String, BigDecimal> zeroSafeClosingQuantities = rows.stream()
                .filter(r -> hasReportTypePrefix(r.getTransactionType(), "3 -"))
                .filter(r -> hasReportTypePrefix(r.getNumberType(), "A -"))
                .collect(Collectors.toMap(
                        InventoryReportService::closingDimensionKey,
                        InventoryReportService::valueOrZero,
                        BigDecimal::add
                ));

        rows.stream()
                .filter(r -> hasReportTypePrefix(r.getTransactionType(), "3 -"))
                .filter(r -> hasReportTypePrefix(r.getNumberType(), "B -"))
                .filter(r -> zeroSafeClosingQuantities
                        .getOrDefault(closingDimensionKey(r), BigDecimal.ZERO)
                        .signum() == 0)
                .forEach(r -> r.setItemTypeTotalValue(BigDecimal.ZERO));
    }

    private static boolean hasReportTypePrefix(String value, String prefix) {
        return value != null && value.startsWith(prefix);
    }

    private static String closingDimensionKey(InventoryReportResponse r) {
        return String.join("|",
                nullToEmpty(r.getSiteName()),
                nullToEmpty(r.getWarehouseName()),
                nullToEmpty(r.getItemCode()),
                nullToEmpty(r.getItemName()),
                nullToEmpty(r.getItemGroup()),
                nullToEmpty(r.getItemType()),
                nullToEmpty(r.getUnitName()),
                nullToEmpty(r.getPeriod()));
    }

    private static BigDecimal valueOrZero(InventoryReportResponse row) {
        return Optional.ofNullable(row.getItemTypeTotalValue()).orElse(BigDecimal.ZERO);
    }

    private static String nullToEmpty(String s) {
        return s != null ? s : "";
    }

    /**
    @Deprecated(forRemoval = true)
    public List<TransactionRequest> loadAllTransactions(Long companyId) {

        List<TransactionRequest> list = new ArrayList<>();

        // Load data 1 lần duy nhất
        var inbound = invHeaderRepo.loadInboundK(companyId);
        var outboundAlert = invHeaderRepo.loadOutboundAlertK(companyId);
        var otherOutbound = invHeaderRepo.loadOtherOutboundK(companyId);
        var adjustment = invHeaderRepo.loadAdjustment(companyId);
        var stockTakeAdjustment = invHeaderRepo.loadStockTakeAdjustment(companyId);
        var transfer = invHeaderRepo.loadTransfer(companyId);
        var lotSplit = invHeaderRepo.loadLotSplit(companyId);
        var transferMerge = invHeaderRepo.loadTransferMerge(companyId);

        // Debug size (không gọi lại DB)
        System.out.println("size loadInbound: " + inbound.size());
        System.out.println("size loadOutboundAlert: " + outboundAlert.size());
        System.out.println("size loadOtherOutbound: " + otherOutbound.size());
        System.out.println("size loadAdjustment: " + adjustment.size());
        System.out.println("size loadStockTakeAdjustment: " + stockTakeAdjustment.size());
        System.out.println("size loadTransfer: " + transfer.size());
        System.out.println("size loadLotSplit: " + lotSplit.size());
        System.out.println("size loadTransferMerge: " + transferMerge.size());

        // Convert DTO tuần tự (an toàn cho JPA)
        inbound.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        outboundAlert.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        otherOutbound.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        adjustment.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        stockTakeAdjustment.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        transfer.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        lotSplit.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        transferMerge.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        return new ArrayList<>(list.stream()
                .collect(Collectors.toMap(
                        t -> Arrays.asList(t.getTransactionCode(), t.getLotId(), t.getItemId(), t.getSiteId(), t.getWarehouseId()),
                        Function.identity(),
                        (existing, replacement) -> existing
                ))
                .values());
    }
     */

    /** Giai đoạn 2: luồng cũ đọc danh mục Kho.
    public List<TransactionRequest> loadAllTransactionsByFilter(InvHeaderFilter filter) {

        List<TransactionRequest> list = new ArrayList<>();

        // Lọc trực tiếp bằng InvHeaderFilter (company/mã hàng/mã kho/khoảng ngày) ngay tại query
        var inbound = invHeaderRepo.loadInboundKByFilter(filter);
        var outboundAlert = invHeaderRepo.loadOutboundAlertKByFilter(filter);
        var otherOutbound = invHeaderRepo.loadOtherOutboundKByFilter(filter);
        var adjustment = invHeaderRepo.loadAdjustmentByFilter(filter);
        var stockTakeAdjustment = invHeaderRepo.loadStockTakeAdjustmentByFilter(filter);
        var transfer = invHeaderRepo.loadTransferByFilter(filter);
        var lotSplit = invHeaderRepo.loadLotSplitByFilter(filter);
        var transferMerge = invHeaderRepo.loadTransferMergeByFilter(filter);

        inbound.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        outboundAlert.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        otherOutbound.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        adjustment.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        stockTakeAdjustment.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        transfer.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        lotSplit.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        transferMerge.stream().map(TransactionRequest::convertDTO).forEach(list::add);

        return new ArrayList<>(list.stream()
                .collect(Collectors.toMap(
                        t -> Arrays.asList(t.getTransactionCode(), t.getLotId(), t.getItemId(), t.getSiteId(), t.getWarehouseId()),
                        Function.identity(),
                        (existing, replacement) -> existing
                ))
                .values());
    }
    */

    public List<TransactionRequest> loadAllTransactionsByFilter(InvHeaderFilter filter) {

        List<TransactionRequest> list = new ArrayList<>();

        // MD chỉ cấp cấu hình giá và tên hàng để lọc; query giữ dimensions/số liệu nghiệp vụ.
        Set<Long> itemIds = invHeaderRepo.findReportItemIds(filter);
        if (itemIds.isEmpty()) {
            return List.of();
        }
        Map<Long, ItemDTO> items = mdCatalog.itemsByIds(RequestContext.of(filter.getCompanyId(), "system"), itemIds);
        if (!items.keySet().containsAll(itemIds)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        Set<Long> averageItemIds = mdCatalog.averageCostItemIds(items.values());
        Set<Long> otherItemIds = mdCatalog.otherCostItemIds(items.values());
        List<Long> matchingItemIds = items.values().stream()
                .filter(item -> filter.getItemNameList() == null || filter.getItemNameList().isEmpty()
                        || filter.getItemNameList().contains(item.getName()))
                .map(ItemDTO::getId).toList();
        if (matchingItemIds.isEmpty()) {
            return List.of();
        }
        InvHeaderFilter queryFilter = InvHeaderFilter.builder()
                .companyId(filter.getCompanyId()).warehouseIdList(filter.getWarehouseIdList())
                .siteIdList(filter.getSiteIdList()).itemIdList(matchingItemIds)
                .itemNameList(filter.getItemNameList()).startDate(filter.getStartDate()).endDate(filter.getEndDate())
                .build();
        List<Object[]> inbound = invHeaderRepo.loadInboundKByFilter(queryFilter);
        List<Object[]> outboundAlert = invHeaderRepo.loadOutboundAlertKByFilter(queryFilter, averageItemIds);
        List<Object[]> otherOutbound = invHeaderRepo.loadOtherOutboundKByFilter(queryFilter, otherItemIds);
        List<InvHeaderResponse> adjustment = invHeaderRepo.loadAdjustmentByFilter(queryFilter);
        List<InvHeaderResponse> stockTakeAdjustment = invHeaderRepo.loadStockTakeAdjustmentByFilter(queryFilter);
        List<InvHeaderResponse> transfer = invHeaderRepo.loadTransferByFilter(queryFilter);
        List<InvHeaderResponse> lotSplit = invHeaderRepo.loadLotSplitByFilter(queryFilter);
        List<InvHeaderResponse> transferMerge = invHeaderRepo.loadTransferMergeByFilter(queryFilter);

        inbound.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        outboundAlert.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        otherOutbound.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        adjustment.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        stockTakeAdjustment.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        transfer.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        lotSplit.stream().map(TransactionRequest::convertDTO).forEach(list::add);
        transferMerge.stream().map(TransactionRequest::convertDTO).forEach(list::add);

        return new ArrayList<>(list.stream()
                .collect(Collectors.toMap(
                        t -> Arrays.asList(t.getTransactionCode(), t.getLotId(), t.getItemId(), t.getSiteId(), t.getWarehouseId()),
                        Function.identity(),
                        (existing, replacement) -> existing
                ))
                .values());
    }
    public Map<Long, String> fetchSiteNameMap(Long companyId) {
        return mdCatalog.allSites(RequestContext.of(companyId, "system")).stream()
                .collect(Collectors.toMap(SiteDTO::getId, SiteDTO::getName));
    }
    public Map<Long, String> fetchWarehouseNameMap(Long companyId) {
        return mdCatalog.allWarehouses(RequestContext.of(companyId, "system")).stream()
                .collect(Collectors.toMap(WarehouseDTO::getId, WarehouseDTO::getName));
    }
    public Map<Long, ItemInfo> fetchItemInfoMap(Long companyId) {
        Map<String, String> categoryNameMap = mdCatalog.allCategories(RequestContext.of(companyId, "system")).stream()
                .collect(Collectors.toMap(
                        c -> c.getId() + "_" + c.getType(),
                        CategoryDetailsDTO::getName
                ));

        Map<String, UnitInfo> unitMap;
        try {
            unitMap = unitSharedService
                    .getAllUnitInfoByCompany(companyId, "all", 1)
                    .stream()
                    .collect(Collectors.toMap(
                            UnitInfo::getCode,
                            Function.identity(),
                            (existing, replacement) -> existing
                    ));
        } catch (Exception e) {
            log.error("Cannot load unit info for company {}", companyId, e);
            unitMap = Collections.emptyMap();
        }

        List<ItemDTO> items = mdCatalog.allItems(RequestContext.of(companyId, "system"));
        Map<Long, ItemInfo> map = new HashMap<>(items.size());

        for (ItemDTO item : items) {
            String unitName = Optional.ofNullable(item.getUnit())
                    .map(unitMap::get)
                    .map(UnitInfo::getName)
                    .orElse("");

            String goodsGroupName = Optional.ofNullable(item.getGoodsGroupId())
                    .map(id -> categoryNameMap.get(id + "_goods-group"))
                    .orElse("");

            String goodsTypeName = Optional.ofNullable(item.getGoodsTypeId())
                    .map(id -> categoryNameMap.get(id + "_goods-type"))
                    .orElse("");

            map.put(item.getId(), new ItemInfo(
                    item.getCode(),
                    item.getName(),
                    unitName,
                    goodsGroupName,
                    goodsTypeName,
                    item.getPricingMethod()
            ));
        }
        return map;
    }

    private Map<ItemSiteKey, BigDecimal> fetchOpeningAverageCosts(
            Long companyId,
            Instant asOf,
            List<Long> itemIds,
            List<Long> siteIds
    ) {
        boolean itemIdsEmpty = itemIds == null || itemIds.isEmpty();
        boolean siteIdsEmpty = siteIds == null || siteIds.isEmpty();
        List<Long> safeItemIds = itemIdsEmpty ? List.of(0L) : itemIds;
        List<Long> safeSiteIds = siteIdsEmpty ? List.of(0L) : siteIds;

        return itemSiteHistoryRepo.findLatestAverageCostsBefore(
                        companyId, asOf,
                        safeItemIds, itemIdsEmpty,
                        safeSiteIds, siteIdsEmpty
                ).stream()
                .filter(row -> row[0] != null && row[1] != null && row[2] != null)
                .collect(Collectors.toMap(
                        row -> new ItemSiteKey(
                                ((Number) row[0]).longValue(),
                                ((Number) row[1]).longValue()),
                        row -> (BigDecimal) row[2],
                        (existing, replacement) -> existing
                ));
    }

    private Map<ItemSiteWarehouseKey, BigDecimal> fetchOpeningOnHand(
            Long companyId,
            Instant asOf,
            List<Long> itemIds,
            List<Long> siteIds,
            List<Long> warehouseIds
    ) {
        boolean itemIdsEmpty = itemIds == null || itemIds.isEmpty();
        boolean siteIdsEmpty = siteIds == null || siteIds.isEmpty();
        boolean warehouseIdsEmpty = warehouseIds == null || warehouseIds.isEmpty();

        return itemWarehouseHistoryRepo.findOnHandSnapshotBefore(
                        companyId,
                        asOf,
                        itemIdsEmpty ? List.of(0L) : itemIds,
                        itemIdsEmpty,
                        siteIdsEmpty ? List.of(0L) : siteIds,
                        siteIdsEmpty,
                        warehouseIdsEmpty ? List.of(0L) : warehouseIds,
                        warehouseIdsEmpty
                ).stream()
                .filter(row -> row[0] != null && row[1] != null && row[2] != null && row[3] != null)
                .collect(Collectors.toMap(
                        row -> new ItemSiteWarehouseKey(
                                ((Number) row[0]).longValue(),
                                ((Number) row[1]).longValue(),
                                ((Number) row[2]).longValue()),
                        row -> (BigDecimal) row[3],
                        BigDecimal::add
                ));
    }

    public Map<ItemSiteWarehouseKey, OpeningBalanceRequest> calculateOpeningBalance(List<TransactionRequest> transactions) {
        Map<ItemSiteWarehouseKey, OpeningBalanceRequest> map = new HashMap<>();
        for (TransactionRequest t : transactions) {
            var key = new ItemSiteWarehouseKey(t.getItemId(), t.getSiteId(), t.getWarehouseId());
            OpeningBalanceRequest ob = map.computeIfAbsent(key,
                    k -> OpeningBalanceRequest.builder()
                            .itemId(k.itemId())
                            .siteId(k.siteId())
                            .warehouseId(k.warehouseId())
                            .build());
            addToOpeningBalance(ob, t);
        }
        return map;
    }

    private void addToOpeningBalance(OpeningBalanceRequest ob, TransactionRequest t) {
        switch (t.getTransactionType()) {
            case "Nhập hàng":
                ob.setSlNhapDk(ob.getSlNhapDk().add(t.getQuantity()));
                ob.setGtNhapDk(ob.getGtNhapDk().add(t.getAmount()));
                break;
            case "Xuất hàng":
                ob.setSlXuatDk(ob.getSlXuatDk().add(t.getQuantity()));
                ob.setGtXuatDk(ob.getGtXuatDk().add(t.getAmount()));
                break;
            case "Điều chỉnh tăng":
                ob.setSlDcTangDk(ob.getSlDcTangDk().add(t.getQuantity()));
                ob.setGtDcTangDk(ob.getGtDcTangDk().add(t.getAmount()));
                break;
            case "Điều chỉnh giảm":
                ob.setSlDcGiamDk(ob.getSlDcGiamDk().add(t.getQuantity()));
                ob.setGtDcGiamDk(ob.getGtDcGiamDk().add(t.getAmount()));
                break;
            case "Điều chuyển từ":
                ob.setSlDcTuDk(ob.getSlDcTuDk().add(t.getQuantity()));
                ob.setGtDcTuDk(ob.getGtDcTuDk().add(t.getAmount()));
                break;
            case "Điều chuyển đến":
                ob.setSlDcDenDk(ob.getSlDcDenDk().add(t.getQuantity()));
                ob.setGtDcDenDk(ob.getGtDcDenDk().add(t.getAmount()));
                break;
            case "Tách lô giảm":
                ob.setSlTachGiamDk(ob.getSlTachGiamDk().add(t.getQuantity()));
                ob.setGtTachGiamDk(ob.getGtTachGiamDk().add(t.getAmount()));
                break;
            case "Lô tách mới":
                ob.setSlTachTangDk(ob.getSlTachTangDk().add(t.getQuantity()));
                ob.setGtTachTangDk(ob.getGtTachTangDk().add(t.getAmount()));
                break;
            case "Gộp lô giảm":
                ob.setSlGopGiamDk(ob.getSlGopGiamDk().add(t.getQuantity()));
                ob.setGtGopGiamDk(ob.getGtGopGiamDk().add(t.getAmount()));
                break;
            case "Gộp lô tăng":
                ob.setSlGopTangDk(ob.getSlGopTangDk().add(t.getQuantity()));
                ob.setGtGopTangDk(ob.getGtGopTangDk().add(t.getAmount()));
                break;
            default:
                log.warn("Unknown transaction type: {}", t.getTransactionType());
        }
    }

    public Map<PeriodKey, PeriodTransactionRequest> calculatePeriodTransactions(
            List<TransactionRequest> transactions,
            Map<ItemSiteWarehouseKey, OpeningBalanceRequest> openingMap) {
        Map<PeriodKey, PeriodTransactionRequest> map = new HashMap<>();
        for (TransactionRequest t : transactions) {

                    PeriodKey key = new PeriodKey(
                            t.getItemId(),
                            t.getSiteId(),
                            t.getWarehouseId());

            PeriodTransactionRequest pt = map.computeIfAbsent(
                    key,
                    k -> PeriodTransactionRequest.builder()
                            .itemId(k.itemId())
                            .siteId(k.siteId())
                            .warehouseId(k.warehouseId())
                            .build());
            addToPeriodTransaction(pt, t);
        }

        // Bổ sung các item chỉ có tồn đầu nhưng không có phát sinh trong kỳ
        for (ItemSiteWarehouseKey key : openingMap.keySet()) {

            map.computeIfAbsent(new PeriodKey(
                            key.itemId(),
                            key.siteId(),
                            key.warehouseId()),
                    k -> PeriodTransactionRequest.builder()
                            .itemId(k.itemId())
                            .siteId(k.siteId())
                            .warehouseId(k.warehouseId())
                            .build());
        }
        return map;
    }

    private void addToPeriodTransaction(PeriodTransactionRequest pt, TransactionRequest t) {
        BigDecimal quantity = t.getQuantity() != null ? t.getQuantity() : BigDecimal.ZERO;
        BigDecimal amount = t.getAmount() != null ? t.getAmount() : BigDecimal.ZERO;
        switch (t.getTransactionType()) {
            case "Nhập hàng":
                pt.setSlNhapTk(pt.getSlNhapTk().add(quantity));
                pt.setGtNhapTk(pt.getGtNhapTk().add(amount));
                break;
            case "Xuất hàng":
                pt.setSlXuatTk(pt.getSlXuatTk().add(quantity));
                pt.setGtXuatTk(pt.getGtXuatTk().add(amount));
                break;
            case "Điều chỉnh tăng":
                pt.setSlDcTangTk(pt.getSlDcTangTk().add(quantity));
                pt.setGtDcTangTk(pt.getGtDcTangTk().add(amount));
                break;
            case "Điều chỉnh giảm":
                pt.setSlDcGiamTk(pt.getSlDcGiamTk().add(quantity));
                pt.setGtDcGiamTk(pt.getGtDcGiamTk().add(amount));
                break;
            case "Điều chuyển từ":
                pt.setSlDcTuTk(pt.getSlDcTuTk().add(quantity));
                pt.setGtDcTuTk(pt.getGtDcTuTk().add(amount));
                break;
            case "Điều chuyển đến":
                pt.setSlDcDenTk(pt.getSlDcDenTk().add(quantity));
                pt.setGtDcDenTk(pt.getGtDcDenTk().add(amount));
                break;
            case "Tách lô giảm":
                pt.setSlTachGiamTk(pt.getSlTachGiamTk().add(quantity));
                pt.setGtTachGiamTk(pt.getGtTachGiamTk().add(amount));
                break;
            case "Lô tách mới":
                pt.setSlTachTangTk(pt.getSlTachTangTk().add(quantity));
                pt.setGtTachTangTk(pt.getGtTachTangTk().add(amount));
                break;
            case "Gộp lô giảm":
                pt.setSlGopGiamTk(pt.getSlGopGiamTk().add(quantity));
                pt.setGtGopGiamTk(pt.getGtGopGiamTk().add(amount));
                break;
            case "Gộp lô tăng":
                pt.setSlGopTangTk(pt.getSlGopTangTk().add(quantity));
                pt.setGtGopTangTk(pt.getGtGopTangTk().add(amount));
                break;
            default:
                log.warn("Unknown transaction type: {}", t.getTransactionType());
        }
    }

    private List<FullDataRequest> buildFullData(Map<PeriodKey, PeriodTransactionRequest> periodMap,
                                                Map<ItemSiteWarehouseKey, OpeningBalanceRequest> openingMap,
                                                Map<Long, ItemInfo> itemInfoMap,
                                                Map<Long, String> siteNameMap,
                                                Map<Long, String> warehouseNameMap,
                                                Map<ItemSiteWarehouseKey, BigDecimal> openingOnHandMap,
                                                Map<ItemSiteKey, BigDecimal> openingAverageCostMap,
                                                Long cid) {
        int scale = configService.getScale(cid);
        int exScale = configService.getExScale(cid);
        List<FullDataRequest> result = new ArrayList<>(periodMap.size());
        for (Map.Entry<PeriodKey, PeriodTransactionRequest> entry : periodMap.entrySet()) {
            PeriodKey key = entry.getKey();
            PeriodTransactionRequest pt = entry.getValue();
            var openingKey = new ItemSiteWarehouseKey(key.itemId(), key.siteId(), key.warehouseId());
            OpeningBalanceRequest ob = openingMap.getOrDefault(openingKey,
                    OpeningBalanceRequest.builder()
                            .itemId(key.itemId())
                            .siteId(key.siteId())
                            .warehouseId(key.warehouseId())
                            .build());

            FullDataRequest fd = new FullDataRequest();
            fd.setItemId(key.itemId());
            fd.setSiteId(key.siteId());
            fd.setWarehouseId(key.warehouseId());
            fd.setPeriod(pt.getPeriod());

            ItemInfo itemInfo = itemInfoMap.get(key.itemId());
            if (itemInfo != null) {
                fd.setItemCode(itemInfo.getCode());
                fd.setItemName(itemInfo.getName());
                fd.setUnitName(itemInfo.getUnitName());
                fd.setItemGroup(itemInfo.getGoodsGroupName());
                fd.setItemType(itemInfo.getGoodsTypeName());
            } else {
                fd.setItemCode("");
                fd.setItemName("");
                fd.setUnitName("");
                fd.setItemGroup("");
                fd.setItemType("");
            }

            fd.setSiteName(siteNameMap.getOrDefault(key.siteId(), ""));
            fd.setWarehouseName(warehouseNameMap.getOrDefault(key.warehouseId(), ""));

            // Opening balance
            BigDecimal slTonDau = ob.getSlNhapDk().subtract(ob.getSlXuatDk())
                    .add(ob.getSlDcTangDk()).subtract(ob.getSlDcGiamDk())
                    .subtract(ob.getSlDcTuDk()).add(ob.getSlDcDenDk())
                    .subtract(ob.getSlTachGiamDk()).add(ob.getSlTachTangDk())
                    .subtract(ob.getSlGopGiamDk()).add(ob.getSlGopTangDk());
            slTonDau = calculateOpeningQuantity(
                    itemInfo != null ? itemInfo.getPricingMethod() : null,
                    slTonDau,
                    openingOnHandMap.get(openingKey)
            );
            fd.setSlTonDau(ConfigUtils.scale(slTonDau.abs(), exScale));

            BigDecimal gtTonDau = ob.getGtNhapDk().subtract(ob.getGtXuatDk())
                    .add(ob.getGtDcTangDk()).subtract(ob.getGtDcGiamDk())
                    .subtract(ob.getGtDcTuDk()).add(ob.getGtDcDenDk())
                    .subtract(ob.getGtTachGiamDk()).add(ob.getGtTachTangDk())
                    .subtract(ob.getGtGopGiamDk()).add(ob.getGtGopTangDk());
            gtTonDau = calculateOpeningAmount(
                    itemInfo != null ? itemInfo.getPricingMethod() : null,
                    slTonDau,
                    gtTonDau,
                    openingAverageCostMap.getOrDefault(
                            new ItemSiteKey(key.itemId(), key.siteId()),
                            openingAverageCostMap.get(new ItemSiteKey(key.itemId(), 0L)))
            );
            fd.setGtTonDau(ConfigUtils.scale(gtTonDau.abs(), scale));

            // Period inbound
            BigDecimal SlNhapTK = pt.getSlNhapTk()
                    .add(pt.getSlDcTangTk())
                    .add(pt.getSlDcDenTk())
                    .add(pt.getSlTachTangTk())
                    .add(pt.getSlGopTangTk());

            fd.setSlNhapTk(ConfigUtils.scale(pt.getSlNhapTk()
                    .add(pt.getSlDcTangTk())
                    .add(pt.getSlDcDenTk())
                    .add(pt.getSlTachTangTk())
                    .add(pt.getSlGopTangTk())
                    .abs(), exScale));

            BigDecimal GtNhapTK = pt.getGtNhapTk()
                    .add(pt.getGtDcTangTk())
                    .add(pt.getGtDcDenTk())
                    .add(pt.getGtTachTangTk())
                    .add(pt.getGtGopTangTk());

            fd.setGtNhapTk(ConfigUtils.scale(pt.getGtNhapTk()
                    .add(pt.getGtDcTangTk())
                    .add(pt.getGtDcDenTk())
                    .add(pt.getGtTachTangTk())
                    .add(pt.getGtGopTangTk())
                    .abs(), scale));

            // Period outbound
            BigDecimal SlXuatTK = pt.getSlXuatTk()
                    .add(pt.getSlDcGiamTk())
                    .add(pt.getSlDcTuTk())
                    .add(pt.getSlTachGiamTk())
                    .add(pt.getSlGopGiamTk());

            fd.setSlXuatTk(ConfigUtils.scale(pt.getSlXuatTk()
                    .add(pt.getSlDcGiamTk())
                    .add(pt.getSlDcTuTk())
                    .add(pt.getSlTachGiamTk())
                    .add(pt.getSlGopGiamTk())
                    .abs(), exScale));

            BigDecimal GtXuatTK = pt.getGtXuatTk()
                    .add(pt.getGtDcGiamTk())
                    .add(pt.getGtDcTuTk())
                    .add(pt.getGtTachGiamTk())
                    .add(pt.getGtGopGiamTk());

            fd.setGtXuatTk(ConfigUtils.scale(pt.getGtXuatTk()
                    .add(pt.getGtDcGiamTk())
                    .add(pt.getGtDcTuTk())
                    .add(pt.getGtTachGiamTk())
                    .add(pt.getGtGopGiamTk())
                    .abs(), scale));

            // Outbound is displayed as a magnitude; subtract it regardless of the source sign.
            BigDecimal closingQuantity = ConfigUtils.scale(
                    slTonDau.add(SlNhapTK).subtract(SlXuatTK.abs()), exScale);
            BigDecimal closingAmount = ConfigUtils.scale(
                    gtTonDau.add(GtNhapTK).subtract(GtXuatTK.abs()), scale);
            fd.setSlTonCuoi(closingQuantity);
            fd.setGtTonCuoi(normalizeClosingAmount(closingQuantity, closingAmount));


            result.add(fd);
        }
        return result;
    }

    static BigDecimal normalizeClosingAmount(BigDecimal closingQuantity, BigDecimal closingAmount) {
        return closingQuantity == null || closingQuantity.signum() == 0
                ? BigDecimal.ZERO
                : closingAmount;
    }

    static BigDecimal calculateOpeningAmount(
            String pricingMethod,
            BigDecimal openingQuantity,
            BigDecimal flowAmount,
            BigDecimal openingAverageCost
    ) {
        if (ApplicationConstants.PricingMethod.MOVING_AVERAGE.name().equals(pricingMethod)
                && openingAverageCost != null) {
            return openingQuantity.multiply(openingAverageCost);
        }
        return flowAmount;
    }

    static BigDecimal calculateOpeningQuantity(
            String pricingMethod,
            BigDecimal flowQuantity,
            BigDecimal snapshotOnHand
    ) {
        if (ApplicationConstants.PricingMethod.MOVING_AVERAGE.name().equals(pricingMethod)
                && snapshotOnHand != null) {
            return snapshotOnHand;
        }
        return flowQuantity;
    }

    private Map<String, InventoryReportResponse> unpivotAndGroup(List<FullDataRequest> fullDataList) {
        Map<String, InventoryReportResponse> reportMap = new HashMap<>();
        for (FullDataRequest fd : fullDataList) {
            addToReport(reportMap, fd, "1 - Tồn đầu kỳ", "A - Số lượng", fd.getSlTonDau());
            addToReport(reportMap, fd, "1 - Tồn đầu kỳ", "B - Giá trị", fd.getGtTonDau());
            addToReport(reportMap, fd, "2 - Nhập trong kỳ", "A - Số lượng", fd.getSlNhapTk());
            addToReport(reportMap, fd, "2 - Nhập trong kỳ", "B - Giá trị", fd.getGtNhapTk());
            addToReport(reportMap, fd, "2 - Xuất trong kỳ", "A - Số lượng", fd.getSlXuatTk());
            addToReport(reportMap, fd, "2 - Xuất trong kỳ", "B - Giá trị", fd.getGtXuatTk());
            addToReport(reportMap, fd, "3 - Tồn cuối kỳ", "A - Số lượng", fd.getSlTonCuoi());
            addToReport(reportMap, fd, "3 - Tồn cuối kỳ", "B - Giá trị", fd.getGtTonCuoi());
        }
        return reportMap;
    }

    private void addToReport(Map<String, InventoryReportResponse> map, FullDataRequest fd,
                             String loaiGd, String loaiSo, BigDecimal giaTri) {
        // Thêm period vào key để nhóm theo tháng
        String key = String.join("|",
                loaiGd, loaiSo,
                fd.getSiteName(),
                fd.getWarehouseName(),
                fd.getItemCode(),
                fd.getItemName(),
                fd.getItemGroup(),
                fd.getItemType(),
                fd.getUnitName(),
                fd.getPeriod());   // Thêm period

        InventoryReportResponse dto = map.get(key);
        if (dto == null) {
            dto = InventoryReportResponse.builder()
                    .transactionType(loaiGd)
                    .numberType(loaiSo)
                    .siteName(fd.getSiteName())
                    .warehouseName(fd.getWarehouseName())
                    .warehouseId(fd.getWarehouseId())
                    .itemCode(fd.getItemCode())
                    .itemName(fd.getItemName())
                    .itemGroup(fd.getItemGroup())
                    .itemType(fd.getItemType())
                    .unitName(fd.getUnitName())
                    .period(fd.getPeriod())
                    .itemTypeTotalValue(BigDecimal.ZERO)
                    .build();
            map.put(key, dto);
        }
        dto.setItemTypeTotalValue(dto.getItemTypeTotalValue().add(giaTri));
    }
}
