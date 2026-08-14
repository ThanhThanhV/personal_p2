package com.xdp.inv.report.inventory.service;

import com.xdp.inv.dto.report.projection.WarehouseMonthlyAmountProjection;
import com.xdp.inv.dto.report.projection.WarehouseMonthlyQtyProjection;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportResponse;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportTotal;
import com.xdp.inv.report.inventory.dto.InventoryBalanceScope;
import com.xdp.inv.report.inventory.dto.InventoryBalanceSort;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.summary.MonthlyWarehouseValuation;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Ghép checkpoint tháng trước với các movement realtime của tháng hiện tại.
 * Không đọc hoặc gọi bất kỳ thành phần nào của inventory-report cũ.
 */
@Service
@RequiredArgsConstructor
public class InventoryBalanceRealtimeReportService {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final InventoryBalanceReportCustomRepo reportRepo;
    private final WarehouseMonthlySummaryRepo summaryRepo;
    private final SiteRepo siteRepo;
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo locationRepo;
    private final ItemRepo itemRepo;
    private final CategoryRepo categoryRepo;
    private final InventoryBalanceUnitEnricher unitEnricher;

    @Transactional(readOnly = true)
    public InventoryBalanceReportResponse search(
            Long companyId, LocalDate fromMonth, LocalDate toMonth,
            Instant asOf, InventoryBalanceReportRequest request
    ) {
        LocalDate checkpointMonth = fromMonth.minusMonths(1);
        boolean hasCheckpoint = reportRepo.hasClosedMonth(companyId, checkpointMonth);
        Instant reportStart = fromMonth.atStartOfDay(BUSINESS_ZONE).toInstant();
        if (!hasCheckpoint && reportRepo.hasMovementBefore(companyId, reportStart, request)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inventory_balance_report_missing_checkpoint);
        }

        InventoryBalanceReportCustomRepo.SearchResult closed = hasCheckpoint
                ? loadCheckpoint(companyId, checkpointMonth, request)
                : emptyCheckpoint();

        Map<BucketKey, InventoryBalanceReportRow> rows = new LinkedHashMap<>();
        closed.rows().forEach(row -> mergeBase(rows, row, request.getScope()));

        Dimensions dimensions = loadDimensions(companyId);
        Set<Long> stockItemIds = dimensions.items.values().stream()
                .filter(item -> Boolean.TRUE.equals(item.getStock())).map(Item::getId).collect(Collectors.toSet());
        // Tính tuần tự từng tháng để nhập ở tháng sau không làm thay đổi WAC xuất của tháng trước.
        for (LocalDate month = fromMonth; !month.isAfter(toMonth); month = month.plusMonths(1)) {
            Instant monthFrom = month.atStartOfDay(BUSINESS_ZONE).toInstant();
            Instant monthBoundary = month.plusMonths(1).atStartOfDay(BUSINESS_ZONE).toInstant();
            Instant monthTo = asOf.isBefore(monthBoundary) ? asOf : monthBoundary;
            if (!monthTo.isAfter(monthFrom)) continue;
            Map<BucketKey, Movement> movements = loadMovements(
                    companyId, monthFrom, monthTo, request.getScope());
            movements.forEach((key, movement) -> {
                InventoryBalanceReportRow base = rows.get(key);
                if (base == null) base = emptyRow(key, dimensions);
                if (!matches(base, request, stockItemIds)) return;
                rows.put(key, appendLive(base, movement));
            });
        }

        List<InventoryBalanceReportRow> enriched = unitEnricher.enrich(companyId, new ArrayList<>(rows.values()));
        List<InventoryBalanceReportRow> filtered = enriched.stream()
                .filter(row -> matches(row, request, stockItemIds))
                .filter(row -> Boolean.TRUE.equals(request.getIncludeZeroRows()) || !isZero(row))
                .sorted(comparator(request))
                .toList();
        InventoryBalanceReportTotal total = total(filtered);
        int fromIndex = Math.min(filtered.size(), Math.multiplyExact(request.getPage(), request.getSize()));
        int toIndex = Math.min(filtered.size(), fromIndex + request.getSize());
        List<InventoryBalanceReportRow> content = filtered.subList(fromIndex, toIndex);
        int totalPages = filtered.isEmpty() ? 0
                : (int) Math.ceil((double) filtered.size() / request.getSize());
        long includedMonths = ChronoUnit.MONTHS.between(fromMonth, toMonth) + 1;

        return new InventoryBalanceReportResponse(
                fromMonth, toMonth, fromMonth, toMonth, includedMonths, true,
                closed.dataClosedAt(), closed.sourceLastModifiedAt(), false,
                true, asOf, request.getScope(), total, content,
                request.getPage(), request.getSize(), filtered.size(), totalPages);
    }

    private InventoryBalanceReportCustomRepo.SearchResult loadCheckpoint(
            Long companyId, LocalDate checkpointMonth, InventoryBalanceReportRequest request
    ) {
        int originalPage = request.getPage();
        int originalSize = request.getSize();
        try {
            request.setPage(0);
            request.setSize(Integer.MAX_VALUE);
            return reportRepo.search(companyId, checkpointMonth, checkpointMonth, request);
        } finally {
            request.setPage(originalPage);
            request.setSize(originalSize);
        }
    }

    private InventoryBalanceReportCustomRepo.SearchResult emptyCheckpoint() {
        return new InventoryBalanceReportCustomRepo.SearchResult(
                List.of(), new InventoryBalanceReportTotal(ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, false),
                0, null, null, 0, null, null, false);
    }

    private Map<BucketKey, Movement> loadMovements(
            Long companyId, Instant from, Instant to, InventoryBalanceScope scope
    ) {
        Map<BucketKey, Movement> result = new HashMap<>();
        try (Stream<WarehouseMonthlyQtyProjection> rows = summaryRepo.sumQtyByMonth(companyId, from, to)) {
            rows.forEach(row -> result.computeIfAbsent(BucketKey.from(row, scope), ignored -> new Movement())
                    .addQty(row));
        }
        try (Stream<WarehouseMonthlyAmountProjection> rows = summaryRepo.sumAmountByMonth(companyId, from, to)) {
            rows.forEach(row -> result.computeIfAbsent(BucketKey.from(row, scope), ignored -> new Movement())
                    .addAmount(row));
        }
        return result;
    }

    private InventoryBalanceReportRow appendLive(InventoryBalanceReportRow base, Movement movement) {
        MonthlyWarehouseValuation.Result valuation = MonthlyWarehouseValuation.calculate(
                base.closingQty(), base.closingAmount(), movement.importQty, movement.importAmount,
                movement.wacExportQty, movement.fixedExportQty, movement.fixedExportAmount);
        BigDecimal liveExportQty = movement.wacExportQty.add(movement.fixedExportQty);
        BigDecimal liveExportAmount = valuation.decreaseAmount();
        return copyAmounts(base,
                base.openingQty(), base.openingAmount(),
                base.importQty().add(movement.importQty), base.importAmount().add(movement.importAmount),
                base.exportQty().add(liveExportQty), base.exportAmount().add(liveExportAmount),
                valuation.closingQty(), valuation.closingAmount());
    }

    private InventoryBalanceReportRow checkpointAsOpening(InventoryBalanceReportRow row) {
        return copyAmounts(row, row.closingQty(), row.closingAmount(), ZERO, ZERO, ZERO, ZERO,
                row.closingQty(), row.closingAmount());
    }

    private void mergeBase(
            Map<BucketKey, InventoryBalanceReportRow> rows,
            InventoryBalanceReportRow source,
            InventoryBalanceScope scope
    ) {
        InventoryBalanceReportRow opening = checkpointAsOpening(source);
        BucketKey key = BucketKey.from(opening, scope);
        rows.merge(key, opening, (left, right) -> copyAmounts(left,
                left.openingQty().add(right.openingQty()), left.openingAmount().add(right.openingAmount()),
                ZERO, ZERO, ZERO, ZERO,
                left.closingQty().add(right.closingQty()), left.closingAmount().add(right.closingAmount())));
    }

    private InventoryBalanceReportRow copyAmounts(
            InventoryBalanceReportRow row, BigDecimal openingQty, BigDecimal openingAmount,
            BigDecimal importQty, BigDecimal importAmount, BigDecimal exportQty, BigDecimal exportAmount,
            BigDecimal closingQty, BigDecimal closingAmount
    ) {
        return new InventoryBalanceReportRow(
                row.siteId(), row.siteCode(), row.siteName(), row.warehouseId(), row.warehouseCode(),
                row.warehouseName(), row.warehouseType(), row.locationType(), row.locationId(),
                row.locationCode(), row.locationName(), row.itemId(), row.itemCode(), row.itemName(),
                row.goodsTypeId(), row.goodsTypeCode(), row.goodsTypeName(), row.goodsGroupId(),
                row.goodsGroupCode(), row.goodsGroupName(), row.pricingMethod(), row.unit(), row.unitName(),
                openingQty, openingAmount, divide(openingAmount, openingQty), importQty, importAmount,
                exportQty, exportAmount, closingQty, closingAmount, divide(closingAmount, closingQty));
    }

    private InventoryBalanceReportRow emptyRow(BucketKey key, Dimensions d) {
        Site site = d.sites.get(key.siteId);
        Warehouse warehouse = d.warehouses.get(key.warehouseId);
        WarehouseLocation location = key.locationId == null ? null : d.locations.get(key.locationId);
        Item item = d.items.get(key.itemId);
        Category goodsType = item == null ? null
                : d.categories.get(categoryKey(item.getGoodsTypeId(), "goods-type"));
        Category goodsGroup = item == null ? null
                : d.categories.get(categoryKey(item.getGoodsGroupId(), "goods-group"));
        return new InventoryBalanceReportRow(
                key.siteId, value(site, Site::getCode), value(site, Site::getName),
                key.warehouseId, value(warehouse, Warehouse::getCode), value(warehouse, Warehouse::getName),
                value(warehouse, Warehouse::getType), key.locationType, key.locationId,
                value(location, WarehouseLocation::getCode), value(location, WarehouseLocation::getName),
                key.itemId, value(item, Item::getCode), value(item, Item::getName),
                item == null ? null : item.getGoodsTypeId(), value(goodsType, Category::getCode),
                value(goodsType, Category::getName), item == null ? null : item.getGoodsGroupId(),
                value(goodsGroup, Category::getCode), value(goodsGroup, Category::getName),
                value(item, Item::getPricingMethod), item == null ? key.unit : item.getUnit(), null,
                ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO);
    }

    private Dimensions loadDimensions(Long companyId) {
        return new Dimensions(index(siteRepo.findByCompanyId(companyId), Site::getId),
                index(warehouseRepo.findByCompanyId(companyId), Warehouse::getId),
                index(locationRepo.findByCompanyId(companyId), WarehouseLocation::getId),
                index(itemRepo.findByCompanyId(companyId), Item::getId),
                categoryRepo.findByCompanyId(companyId).stream()
                        .filter(category -> category.getId() != null && category.getType() != null)
                        .collect(Collectors.toMap(
                                category -> categoryKey(category.getId(), category.getType()),
                                Function.identity(), (first, ignored) -> first)));
    }

    private boolean matches(
            InventoryBalanceReportRow row, InventoryBalanceReportRequest r, Set<Long> stockItemIds
    ) {
        if (!contains(r.getSiteIds(), row.siteId()) || !containsText(r.getSiteCodes(), row.siteCode())) return false;
        if (!contains(r.getWarehouseIds(), row.warehouseId())
                || !containsText(r.getWarehouseCodes(), row.warehouseCode())
                || !containsText(r.getWarehouseTypes(), row.warehouseType())) return false;
        if (r.getScope() == InventoryBalanceScope.LOCATION
                && (!contains(r.getLocationIds(), row.locationId())
                || !containsText(r.getLocationCodes(), row.locationCode())
                || !containsText(r.getLocationTypes(), row.locationType()))) return false;
        if (!contains(r.getItemIds(), row.itemId()) || !containsText(r.getItemCodes(), row.itemCode())
                || !containsText(r.getItemNames(), row.itemName())) return false;
        if (!contains(r.getGoodsTypeIds(), row.goodsTypeId())
                || !containsText(r.getGoodsTypeCodes(), row.goodsTypeCode())) return false;
        if (!contains(r.getGoodsGroupIds(), row.goodsGroupId())
                || !containsText(r.getGoodsGroupCodes(), row.goodsGroupCode())) return false;
        if (!containsText(r.getPricingMethods(), row.pricingMethod()) || !containsText(r.getUnits(), row.unit())) return false;
        if (Boolean.TRUE.equals(r.getStockOnly())) {
            if (!stockItemIds.contains(row.itemId())) return false;
        }
        String keyword = r.getKeyword();
        if (keyword == null || keyword.isBlank()) return true;
        String text = Stream.of(row.siteCode(), row.siteName(), row.warehouseCode(), row.warehouseName(),
                        row.locationCode(), row.locationName(), row.itemCode(), row.itemName(),
                        row.goodsTypeCode(), row.goodsTypeName(), row.goodsGroupCode(), row.goodsGroupName())
                .filter(Objects::nonNull).collect(Collectors.joining(" ")).toLowerCase(Locale.ROOT);
        return text.contains(keyword.trim().toLowerCase(Locale.ROOT));
    }

    private Comparator<InventoryBalanceReportRow> comparator(InventoryBalanceReportRequest request) {
        Function<InventoryBalanceReportRow, Comparable<?>> field = switch (request.getSortBy()) {
            case SITE -> InventoryBalanceReportRow::siteName;
            case WAREHOUSE -> InventoryBalanceReportRow::warehouseName;
            case LOCATION -> InventoryBalanceReportRow::locationName;
            case ITEM_NAME -> InventoryBalanceReportRow::itemName;
            case OPENING_QTY -> InventoryBalanceReportRow::openingQty;
            case IMPORT_QTY -> InventoryBalanceReportRow::importQty;
            case EXPORT_QTY -> InventoryBalanceReportRow::exportQty;
            case CLOSING_QTY -> InventoryBalanceReportRow::closingQty;
            case OPENING_AMOUNT -> InventoryBalanceReportRow::openingAmount;
            case IMPORT_AMOUNT -> InventoryBalanceReportRow::importAmount;
            case EXPORT_AMOUNT -> InventoryBalanceReportRow::exportAmount;
            case CLOSING_AMOUNT -> InventoryBalanceReportRow::closingAmount;
            default -> InventoryBalanceReportRow::itemCode;
        };
        Comparator<InventoryBalanceReportRow> comparator = Comparator.comparing(
                field, (left, right) -> compare(left, right));
        if ("DESC".equals(request.getSortDirection())) comparator = comparator.reversed();
        return comparator.thenComparing(row -> Objects.toString(row.itemCode(), ""))
                .thenComparing(row -> Objects.requireNonNullElse(row.itemId(), 0L));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private int compare(Comparable left, Comparable right) {
        if (left == right) return 0;
        if (left == null) return 1;
        if (right == null) return -1;
        return left.compareTo(right);
    }

    private InventoryBalanceReportTotal total(List<InventoryBalanceReportRow> rows) {
        return new InventoryBalanceReportTotal(sum(rows, InventoryBalanceReportRow::openingQty),
                sum(rows, InventoryBalanceReportRow::openingAmount), sum(rows, InventoryBalanceReportRow::importQty),
                sum(rows, InventoryBalanceReportRow::importAmount), sum(rows, InventoryBalanceReportRow::exportQty),
                sum(rows, InventoryBalanceReportRow::exportAmount), sum(rows, InventoryBalanceReportRow::closingQty),
                sum(rows, InventoryBalanceReportRow::closingAmount),
                rows.stream().map(InventoryBalanceReportRow::unit).filter(Objects::nonNull).distinct().count() > 1);
    }

    private BigDecimal sum(List<InventoryBalanceReportRow> rows, Function<InventoryBalanceReportRow, BigDecimal> field) {
        return rows.stream().map(field).reduce(ZERO, BigDecimal::add);
    }

    private boolean isZero(InventoryBalanceReportRow row) {
        return Stream.of(row.openingQty(), row.openingAmount(), row.importQty(), row.importAmount(),
                row.exportQty(), row.exportAmount(), row.closingQty(), row.closingAmount())
                .allMatch(value -> value == null || value.signum() == 0);
    }

    private BigDecimal divide(BigDecimal amount, BigDecimal qty) {
        return qty == null || qty.signum() == 0 ? ZERO
                : amount.divide(qty, java.math.MathContext.DECIMAL128);
    }

    private boolean contains(List<Long> values, Long value) {
        return values == null || values.isEmpty() || values.contains(value);
    }

    private boolean containsText(List<String> values, String value) {
        return values == null || values.isEmpty() || values.stream().filter(Objects::nonNull)
                .anyMatch(expected -> expected.equalsIgnoreCase(Objects.toString(value, "")));
    }

    private <T, V> Map<V, T> index(List<T> values, Function<T, V> key) {
        return values.stream().collect(Collectors.toMap(key, Function.identity(), (first, ignored) -> first));
    }

    private <T> String value(T object, Function<T, String> getter) {
        return object == null ? null : getter.apply(object);
    }

    private static String categoryKey(Long id, String type) {
        return id == null ? null : id + "|" + type;
    }

    private record BucketKey(Long siteId, Long warehouseId, String locationType, Long locationId,
                             Long itemId, String unit) {
        static BucketKey from(InventoryBalanceReportRow row, InventoryBalanceScope scope) {
            return new BucketKey(row.siteId(), row.warehouseId(),
                    scope == InventoryBalanceScope.LOCATION ? row.locationType() : null,
                    scope == InventoryBalanceScope.LOCATION ? row.locationId() : null,
                    row.itemId(), row.unit());
        }

        static BucketKey from(WarehouseMonthlyQtyProjection row, InventoryBalanceScope scope) {
            return new BucketKey(row.getSiteId(), row.getWarehouseId(),
                    scope == InventoryBalanceScope.LOCATION ? row.getLocationType() : null,
                    scope == InventoryBalanceScope.LOCATION ? row.getLocationId() : null,
                    row.getItemId(), row.getUnit());
        }

        static BucketKey from(WarehouseMonthlyAmountProjection row, InventoryBalanceScope scope) {
            return new BucketKey(row.getSiteId(), row.getWarehouseId(),
                    scope == InventoryBalanceScope.LOCATION ? row.getLocationType() : null,
                    scope == InventoryBalanceScope.LOCATION ? row.getLocationId() : null,
                    row.getItemId(), row.getUnit());
        }
    }

    private static final class Movement {
        private BigDecimal importQty = ZERO;
        private BigDecimal wacExportQty = ZERO;
        private BigDecimal fixedExportQty = ZERO;
        private BigDecimal importAmount = ZERO;
        private BigDecimal fixedExportAmount = ZERO;

        Movement addQty(WarehouseMonthlyQtyProjection row) {
            importQty = importQty.add(nvl(row.getImportQty()));
            wacExportQty = wacExportQty.add(nvl(row.getExportQty()));
            fixedExportQty = fixedExportQty.add(nvl(row.getFixedExportQty()));
            return this;
        }

        Movement addAmount(WarehouseMonthlyAmountProjection row) {
            importAmount = importAmount.add(nvl(row.getImportAmount()));
            fixedExportAmount = fixedExportAmount.add(nvl(row.getFixedExportAmount()));
            return this;
        }

        private static BigDecimal nvl(BigDecimal value) {
            return value == null ? ZERO : value;
        }
    }

    private record Dimensions(Map<Long, Site> sites, Map<Long, Warehouse> warehouses,
                              Map<Long, WarehouseLocation> locations, Map<Long, Item> items,
                              Map<String, Category> categories) {
    }
}
