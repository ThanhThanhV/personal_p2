package com.xdp.inv.report.inventory.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportResponse;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportTotal;
import com.xdp.inv.report.inventory.dto.InventoryBalanceScope;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.service.summary.MonthlyWarehouseValuation;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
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

// Nhập-xuất-tồn: checkpoint closed đúng tháng trước + phát sinh từng tháng theo bucket.
// SQL trả lượng history và nhóm tiền; Java tính WAC rồi lọc/tổng/phân trang toàn tập.
// Ví dụ cùng một bucket/tháng: đầu 10 cái, tiền 100; nhập 10 cái, tiền 200; xuất WAC 5 cái.
// Giá bình quân WAC=(100+200)/(10+10)=15/cái; tiền xuất=5×15=75.
// Cuối=10+10-5=15 cái, tiền=100+200-75=225; tháng tiếp theo bắt đầu từ 15 cái/225 tiền.
// WAREHOUSE cộng vị trí; LOCATION giữ location; thiếu checkpoint dùng đầu 0.
@Service
@RequiredArgsConstructor
public class InventoryBalanceRealtimeReportService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final InventoryBalanceReportCustomRepo reportRepo;
    private final InventoryBalanceUnitEnricher unitEnricher;
    private final ReportScalePolicy scalePolicy;

    private final MdInventoryCatalog mdCatalog;

    private final ObjectMapper objectMapper;

    // Nhận kỳ đã chuẩn hóa, lấy dataset đầy đủ và áp dụng WAC tuần tự theo bucket/tháng. Sau định giá mới
    // enrich đơn vị, làm tròn/lọc/sort, tính total rồi cắt trang Java.
    @Transactional(readOnly = true)
    public InventoryBalanceReportResponse search(
            RequestContext context,
            LocalDate fromMonth,
            LocalDate toMonth,
            Instant asOf,
            InventoryBalanceReportRequest request) {
        Long cid = context.getCompanyId();
        Set<Long> itemIds = reportRepo.findItemIds(cid, fromMonth, toMonth, asOf, request);
        Map<Long, ItemDTO> items = mdCatalog.itemsByIds(context, itemIds);
        if (!items.keySet().containsAll(itemIds)) {
            // Không để thiếu cấu hình MD làm rơi movement khỏi nhánh định giá.
            throw new BusinessException(ValidationCode.request_invalid);
        }
        String catalog;
        try {
            catalog = objectMapper.writeValueAsString(mdCatalog.itemConfigurations(items.values()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize MD inventory valuation configuration", exception);
        }
        InventoryBalanceReportCustomRepo.ReportDataset dataset =
                reportRepo.searchReportDataset(cid, fromMonth, toMonth, asOf, request, catalog);
        Map<BucketKey, InventoryBalanceReportRow> rows = new LinkedHashMap<>();
        Set<Long> stockItemIds =
                items.values().stream()
                        .filter(item -> Boolean.TRUE.equals(item.getStock()))
                        .map(ItemDTO::getId)
                        .collect(Collectors.toSet());
        // SQL đã sắp theo bucket/tháng; Java chỉ áp dụng calculator WAC tuần tự.
        for (InventoryBalanceReportCustomRepo.ReportDataRow source : dataset.rows()) {
            BucketKey key = BucketKey.from(source.dimensions(), request.getScope());
            InventoryBalanceReportRow base =
                    rows.computeIfAbsent(
                            key,
                            ignored ->
                                    copyAmounts(
                                            source.dimensions(),
                                            source.openingQty(),
                                            source.openingAmount(),
                                            ZERO,
                                            ZERO,
                                            ZERO,
                                            ZERO,
                                            source.openingQty(),
                                            source.openingAmount()));
            Movement movement = new Movement();
            movement.importQty = source.importQty();
            movement.wacExportQty = source.wacExportQty();
            movement.fixedExportQty = source.fixedExportQty();
            movement.importAmount = source.importAmount();
            movement.fixedExportAmount = source.fixedExportAmount();
            rows.put(key, appendLive(base, movement, !source.checkpointPresent()));
        }

        ReportScalePolicy.Scale scale = scalePolicy.resolve(context);
        List<InventoryBalanceReportRow> enriched =
                unitEnricher.enrich(context, enrichDimensions(context, rows.values(), items));
        List<InventoryBalanceReportRow> filtered =
                enriched.stream()
                        .map(row -> scaleRow(row, scale))
                        .filter(row -> matches(row, request, stockItemIds))
                        .filter(
                                row ->
                                        Boolean.TRUE.equals(request.getIncludeZeroRows())
                                                || !isZero(row))
                        .sorted(comparator(request))
                        .toList();
        InventoryBalanceReportTotal total = total(filtered);
        int fromIndex =
                Math.min(filtered.size(), Math.multiplyExact(request.getPage(), request.getSize()));
        int toIndex = Math.min(filtered.size(), fromIndex + request.getSize());
        List<InventoryBalanceReportRow> content = filtered.subList(fromIndex, toIndex);
        int totalPages =
                filtered.isEmpty()
                        ? 0
                        : (int) Math.ceil((double) filtered.size() / request.getSize());
        long includedMonths = ChronoUnit.MONTHS.between(fromMonth, toMonth) + 1;

        return new InventoryBalanceReportResponse(
                fromMonth,
                toMonth,
                fromMonth,
                toMonth,
                includedMonths,
                true,
                dataset.dataClosedAt(),
                dataset.sourceLastModifiedAt(),
                false,
                asOf,
                request.getScope(),
                total,
                content,
                request.getPage(),
                request.getSize(),
                filtered.size(),
                totalPages
        );
    }

    private List<InventoryBalanceReportRow> enrichDimensions(RequestContext context,
            Collection<InventoryBalanceReportRow> rows, Map<Long, ItemDTO> items) {
        List<Object[]> dimensions = new ArrayList<>(rows.size());
        Set<Long> categoryIds = new HashSet<>();
        for (InventoryBalanceReportRow row : rows) {
            // Item đã nạp trước SQL để định giá; chỉ nạp thêm các chiều kho/vị trí có trong kết quả.
            dimensions.add(new Object[]{null, row.siteId(), row.warehouseId(), row.locationId()});
            ItemDTO item = row.itemId() == null ? null : items.get(row.itemId());
            if (item != null) {
                if (item.getGoodsTypeId() != null) {
                    categoryIds.add(item.getGoodsTypeId());
                }
                if (item.getGoodsGroupId() != null) {
                    categoryIds.add(item.getGoodsGroupId());
                }
            }
        }
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(context, dimensions);
        Map<Long, CategoryDetailsDTO> categories = mdCatalog.categoriesByIds(context, categoryIds);
        List<InventoryBalanceReportRow> result = new ArrayList<>(rows.size());
        for (InventoryBalanceReportRow row : rows) {
            ItemDTO item = row.itemId() == null ? null : items.get(row.itemId());
            SiteDTO site = row.siteId() == null ? null : references.getSites().get(row.siteId());
            WarehouseDTO warehouse = row.warehouseId() == null ? null : references.getWarehouses().get(row.warehouseId());
            WarehouseLocationDTO location = row.locationId() == null ? null : references.getLocations().get(row.locationId());
            CategoryDetailsDTO type = item == null || item.getGoodsTypeId() == null ? null : categories.get(item.getGoodsTypeId());
            CategoryDetailsDTO group = item == null || item.getGoodsGroupId() == null ? null : categories.get(item.getGoodsGroupId());
            if (type != null && !"goods-type".equals(type.getType())) {
                type = null;
            }
            if (group != null && !"goods-group".equals(group.getType())) {
                group = null;
            }
            result.add(new InventoryBalanceReportRow(
                    row.siteId(),
                    site == null ? null : site.getCode(),
                    site == null ? null : site.getName(),
                    row.warehouseId(),
                    warehouse == null ? null : warehouse.getCode(),
                    warehouse == null ? null : warehouse.getName(),
                    warehouse == null ? null : warehouse.getType(),
                    row.locationType(),
                    row.locationId(),
                    location == null ? null : location.getCode(),
                    location == null ? null : location.getName(),
                    row.itemId(),
                    item == null ? null : item.getCode(),
                    item == null ? null : item.getName(),
                    item == null ? null : item.getGoodsTypeId(),
                    type == null ? null : type.getCode(),
                    type == null ? null : type.getName(),
                    item == null ? null : item.getGoodsGroupId(),
                    group == null ? null : group.getCode(),
                    group == null ? null : group.getName(),
                    item == null ? null : item.getPricingMethod(),
                    row.unit(),
                    row.unitName(),
                    row.openingQty(),
                    row.openingAmount(),
                    row.openingAverageCost(),
                    row.importQty(),
                    row.importAmount(),
                    row.exportQty(),
                    row.exportAmount(),
                    row.closingQty(),
                    row.closingAmount(),
                    row.closingAverageCost()
            ));
        }
        return result;
    }

    // Công thức mỗi tháng: WAC=(A0+Ain)/(Q0+Qin), Aout=Qw×WAC+Af; Qclose=Q0+Qin−Qw−Qf, Aclose=A0+Ain−Aout.
    // Lượng cuối 0 đặt tiền cuối 0; có checkpoint dùng calculator kiểm tra bất biến.
    // Q0/A0: lượng/tiền đầu tháng; Qin/Ain: lượng/tiền nhập; Qw: xuất WAC; Qf/Af: lượng/tiền xuất cố định.
    // Ví dụ đầu 100/1000, nhập 50/800, xuất WAC 30, xuất cố định 10/130: WAC=1800/150=12.
    // Tiền xuất=30×12+130=490; cuối=150-30-10=110, tiền=1800-490=1310; không định giá lại Af=130.
    private InventoryBalanceReportRow appendLive(
            InventoryBalanceReportRow base,
            Movement movement,
            boolean allowNegativeWithoutCheckpoint) {
        if (allowNegativeWithoutCheckpoint) {
            BigDecimal valuedQty = base.closingQty().add(movement.importQty);
            BigDecimal valuedAmount = base.closingAmount().add(movement.importAmount);
            BigDecimal exportQty = movement.wacExportQty.add(movement.fixedExportQty);
            BigDecimal averageCost = divide(valuedAmount, valuedQty);
            BigDecimal exportAmount =
                    movement.wacExportQty.multiply(averageCost).add(movement.fixedExportAmount);
            BigDecimal closingQty = valuedQty.subtract(exportQty);
            BigDecimal closingAmount = valuedAmount.subtract(exportAmount);
            if (closingQty.signum() == 0) closingAmount = ZERO;
            return copyAmounts(
                    base,
                    base.openingQty(),
                    base.openingAmount(),
                    base.importQty().add(movement.importQty),
                    base.importAmount().add(movement.importAmount),
                    base.exportQty().add(exportQty),
                    base.exportAmount().add(exportAmount),
                    closingQty,
                    closingAmount);
        }
        MonthlyWarehouseValuation.Result valuation =
                MonthlyWarehouseValuation.calculate(
                        base.closingQty(),
                        base.closingAmount(),
                        movement.importQty,
                        movement.importAmount,
                        movement.wacExportQty,
                        movement.fixedExportQty,
                        movement.fixedExportAmount);
        BigDecimal liveExportQty = movement.wacExportQty.add(movement.fixedExportQty);
        BigDecimal liveExportAmount = valuation.decreaseAmount();
        return copyAmounts(
                base,
                base.openingQty(),
                base.openingAmount(),
                base.importQty().add(movement.importQty),
                base.importAmount().add(movement.importAmount),
                base.exportQty().add(liveExportQty),
                base.exportAmount().add(liveExportAmount),
                valuation.closingQty(),
                valuation.closingAmount());
    }

    // Tạo row mới, giữ nguyên dimensions và tính lại đơn giá bình quân đầu/cuối từ các số dư mới.
    private InventoryBalanceReportRow copyAmounts(
            InventoryBalanceReportRow row,
            BigDecimal openingQty,
            BigDecimal openingAmount,
            BigDecimal importQty,
            BigDecimal importAmount,
            BigDecimal exportQty,
            BigDecimal exportAmount,
            BigDecimal closingQty,
            BigDecimal closingAmount) {
        return new InventoryBalanceReportRow(
                row.siteId(),
                row.siteCode(),
                row.siteName(),
                row.warehouseId(),
                row.warehouseCode(),
                row.warehouseName(),
                row.warehouseType(),
                row.locationType(),
                row.locationId(),
                row.locationCode(),
                row.locationName(),
                row.itemId(),
                row.itemCode(),
                row.itemName(),
                row.goodsTypeId(),
                row.goodsTypeCode(),
                row.goodsTypeName(),
                row.goodsGroupId(),
                row.goodsGroupCode(),
                row.goodsGroupName(),
                row.pricingMethod(),
                row.unit(),
                row.unitName(),
                openingQty,
                openingAmount,
                divide(openingAmount, openingQty),
                importQty,
                importAmount,
                exportQty,
                exportAmount,
                closingQty,
                closingAmount,
                divide(closingAmount, closingQty)
        );
    }

    private InventoryBalanceReportRow scaleRow(
            InventoryBalanceReportRow row, ReportScalePolicy.Scale scale) {
        return new InventoryBalanceReportRow(
                row.siteId(),
                row.siteCode(),
                row.siteName(),
                row.warehouseId(),
                row.warehouseCode(),
                row.warehouseName(),
                row.warehouseType(),
                row.locationType(),
                row.locationId(),
                row.locationCode(),
                row.locationName(),
                row.itemId(),
                row.itemCode(),
                row.itemName(),
                row.goodsTypeId(),
                row.goodsTypeCode(),
                row.goodsTypeName(),
                row.goodsGroupId(),
                row.goodsGroupCode(),
                row.goodsGroupName(),
                row.pricingMethod(),
                row.unit(),
                row.unitName(),
                scale.quantity(row.openingQty()),
                scale.amount(row.openingAmount()),
                scale.amount(row.openingAverageCost()),
                scale.quantity(row.importQty()),
                scale.amount(row.importAmount()),
                scale.quantity(row.exportQty()),
                scale.amount(row.exportAmount()),
                scale.quantity(row.closingQty()),
                scale.amount(row.closingAmount()),
                scale.amount(row.closingAverageCost())
        );
    }

    // Filter tên/mã theo MD sau định giá; total và paging luôn dùng toàn tập đã map.
    private boolean matches(
            InventoryBalanceReportRow row,
            InventoryBalanceReportRequest r,
            Set<Long> stockItemIds) {
        if (!contains(r.getSiteIds(), row.siteId())
                || !containsText(r.getSiteCodes(), row.siteCode())) return false;
        if (!contains(r.getWarehouseIds(), row.warehouseId())
                || !containsText(r.getWarehouseCodes(), row.warehouseCode())
                || !containsText(r.getWarehouseTypes(), row.warehouseType())) return false;
        if (r.getScope() == InventoryBalanceScope.LOCATION
                && (!contains(r.getLocationIds(), row.locationId())
                        || !containsText(r.getLocationCodes(), row.locationCode())
                        || !containsText(r.getLocationTypes(), row.locationType()))) return false;
        if (!contains(r.getItemIds(), row.itemId())
                || !containsText(r.getItemCodes(), row.itemCode())
                || !containsText(r.getItemNames(), row.itemName())) return false;
        if (!contains(r.getGoodsTypeIds(), row.goodsTypeId())
                || !containsText(r.getGoodsTypeCodes(), row.goodsTypeCode())) return false;
        if (!contains(r.getGoodsGroupIds(), row.goodsGroupId())
                || !containsText(r.getGoodsGroupCodes(), row.goodsGroupCode())) return false;
        if (!containsText(r.getPricingMethods(), row.pricingMethod())
                || !containsText(r.getUnits(), row.unit())) return false;
        if (Boolean.TRUE.equals(r.getStockOnly())) {
            if (!stockItemIds.contains(row.itemId())) return false;
        }
        String keyword = r.getKeyword();
        if (keyword == null || keyword.isBlank()) return true;
        String text =
                Stream.of(
                                row.siteCode(),
                                row.siteName(),
                                row.warehouseCode(),
                                row.warehouseName(),
                                row.locationCode(),
                                row.locationName(),
                                row.itemCode(),
                                row.itemName(),
                                row.goodsTypeCode(),
                                row.goodsTypeName(),
                                row.goodsGroupCode(),
                                row.goodsGroupName())
                        .filter(Objects::nonNull)
                        .collect(Collectors.joining(" "))
                        .toLowerCase(Locale.ROOT);
        return text.contains(keyword.trim().toLowerCase(Locale.ROOT));
    }

    // Tạo comparator động theo cột/chiều sort; item code và item ID là khóa phụ để thứ tự luôn ổn định.
    private Comparator<InventoryBalanceReportRow> comparator(
            InventoryBalanceReportRequest request) {
        Function<InventoryBalanceReportRow, Comparable<?>> field =
                switch (request.getSortBy()) {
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
        Comparator<InventoryBalanceReportRow> comparator =
                Comparator.comparing(field, (left, right) -> compare(left, right));
        if ("DESC".equals(request.getSortDirection())) comparator = comparator.reversed();
        return comparator
                .thenComparing(row -> Objects.toString(row.itemCode(), ""))
                .thenComparing(row -> Objects.requireNonNullElse(row.itemId(), 0L));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    // So sánh null-last dùng chung cho chuỗi và BigDecimal trong comparator động.
    private int compare(Comparable left, Comparable right) {
        if (left == right) return 0;
        if (left == null) return 1;
        if (right == null) return -1;
        return left.compareTo(right);
    }

    // Tính tổng trên toàn bộ dòng sau filter nhưng trước paging; mixedUnits cảnh báo khi cộng nhiều đơn vị.
    private InventoryBalanceReportTotal total(List<InventoryBalanceReportRow> rows) {
        return new InventoryBalanceReportTotal(
                sum(rows, InventoryBalanceReportRow::openingQty),
                sum(rows, InventoryBalanceReportRow::openingAmount),
                sum(rows, InventoryBalanceReportRow::importQty),
                sum(rows, InventoryBalanceReportRow::importAmount),
                sum(rows, InventoryBalanceReportRow::exportQty),
                sum(rows, InventoryBalanceReportRow::exportAmount),
                sum(rows, InventoryBalanceReportRow::closingQty),
                sum(rows, InventoryBalanceReportRow::closingAmount),
                rows.stream()
                            .map(InventoryBalanceReportRow::unit)
                            .filter(Objects::nonNull)
                            .distinct()
                            .count()
                    > 1
        );
    }

    // Cộng một cột BigDecimal của toàn bộ kết quả với giá trị khởi tạo bằng 0.
    private BigDecimal sum(
            List<InventoryBalanceReportRow> rows,
            Function<InventoryBalanceReportRow, BigDecimal> field) {
        return rows.stream().map(field).reduce(ZERO, BigDecimal::add);
    }

    // Xác định dòng không có số dư và không có bất kỳ phát sinh số lượng/giá trị nào.
    private boolean isZero(InventoryBalanceReportRow row) {
        return Stream.of(
                        row.openingQty(),
                        row.openingAmount(),
                        row.importQty(),
                        row.importAmount(),
                        row.exportQty(),
                        row.exportAmount(),
                        row.closingQty(),
                        row.closingAmount())
                .allMatch(value -> value == null || value.signum() == 0);
    }

    // Tính đơn giá bình quân bằng DECIMAL128; số lượng 0 luôn cho đơn giá 0 để tránh chia cho 0.
    private BigDecimal divide(BigDecimal amount, BigDecimal qty) {
        return qty == null || qty.signum() == 0
                ? ZERO
                : amount.divide(qty, java.math.MathContext.DECIMAL128);
    }

    // Danh sách ID null/rỗng nghĩa là chấp nhận mọi giá trị.
    private boolean contains(List<Long> values, Long value) {
        return values == null || values.isEmpty() || values.contains(value);
    }

    // Danh sách text null/rỗng nghĩa là không lọc; so sánh chính xác và không phân biệt hoa thường.
    private boolean containsText(List<String> values, String value) {
        return values == null
                || values.isEmpty()
                || values.stream()
                        .filter(Objects::nonNull)
                        .anyMatch(
                                expected -> expected.equalsIgnoreCase(Objects.toString(value, "")));
    }

    // Khóa gom dữ liệu. Scope WAREHOUSE cố ý bỏ location; scope LOCATION giữ location type/id để bung chi
    // tiết.
    private record BucketKey(
            Long siteId,

            Long warehouseId,

            String locationType,

            Long locationId,

            Long itemId,

            String unit
    ) {
        static BucketKey from(InventoryBalanceReportRow row, InventoryBalanceScope scope) {
            return new BucketKey(
                    row.siteId(),
                    row.warehouseId(),
                    scope == InventoryBalanceScope.LOCATION ? row.locationType() : null,
                    scope == InventoryBalanceScope.LOCATION ? row.locationId() : null,
                    row.itemId(),
                    row.unit()
            );
        }
    }

    // Movement đã tổng hợp cho một bucket-tháng, tách phần xuất WAC và xuất giữ nguyên giá gốc.
    private static final class Movement {
        private BigDecimal importQty = ZERO;
        private BigDecimal wacExportQty = ZERO;
        private BigDecimal fixedExportQty = ZERO;
        private BigDecimal importAmount = ZERO;
        private BigDecimal fixedExportAmount = ZERO;
    }
}
