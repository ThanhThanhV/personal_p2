package com.xdp.inv.report.closing_inventory.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.closing_inventory.dto.ClosingInventoryReportRequest;
import com.xdp.inv.report.closing_inventory.dto.ClosingInventoryReportResponse;
import com.xdp.inv.report.closing_inventory.dto.ClosingInventoryReportRow;
import com.xdp.inv.report.closing_inventory.dto.ClosingInventoryReportTotal;
import com.xdp.inv.report.closing_inventory.repository.ClosingInventoryReportRepository.Row;
import com.xdp.inv.report.closing_inventory.repository.ClosingInventoryReportRepository;
import com.xdp.inv.report.common.ReportPaging;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceSort;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

// Tồn cuối: snapshot on_hand mới nhất tại asOf, không cộng các snapshot lịch sử.
// Lấy đủ kho trong site để định giá site+hàng+unit; phân bổ xong mới lọc kho/phân trang.
// Ví dụ một hàng dùng giá bình quân, cùng site/unit: kho A tồn 2 cái, B tồn 3 cái; tiền site=70.
// WAC site=70/(2+3)=14/cái; phân bổ A=2×14=28, B=3×14=42; tổng tiền kho=70.
// Lọc chỉ kho A vẫn định giá bằng cả A+B trước, nên A vẫn nhận 28, không nhận toàn bộ 70.
// Giá chuẩn theo snapshot lô; dư làm tròn vào kho lượng khác 0 lớn nhất; không chấp nhận lượng âm.
@Service
@RequiredArgsConstructor
public class ClosingInventoryReportService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final MathContext MATH = MathContext.DECIMAL128;
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ClosingInventoryReportRepository repository;
    private final ReportScalePolicy scalePolicy;
    private final MdInventoryCatalog mdCatalog;
    private final ObjectMapper objectMapper;

    // Xác định mốc snapshot, nạp đủ kho cùng site rồi phân bổ giá trị theo site+hàng+unit. Sau phân bổ mới
    // làm tròn/lọc/sort/tính total và cắt trang, giữ giá không phụ thuộc filter kho.
    public ClosingInventoryReportResponse search(
            RequestContext context,
            ClosingInventoryReportRequest input,
            Integer page,
            Integer size) {
        if (context == null || context.getCompanyId() == null)
            throw new IllegalArgumentException("cid is required");
        ClosingInventoryReportRequest request =
                input == null ? new ClosingInventoryReportRequest() : input;
        int normalizedPage = ReportPaging.page(page);
        int normalizedSize = ReportPaging.size(size);
        PeriodEnd periodEnd = resolvePeriodEnd(context.getCompanyId(), request);
        if (periodEnd == null) return empty(null, normalizedPage, normalizedSize);

        ReportScalePolicy.Scale scale = scalePolicy.resolve(context);
        // Luôn lấy toàn bộ kho trước. Không đẩy bộ lọc kho xuống SQL vì giá vốn của một kho phải được tính từ
        // số liệu của tất cả kho cùng nhà máy, mặt hàng và đơn vị tính.
        List<Object[]> dimensions = repository.findDimensions(context.getCompanyId(), periodEnd.toExclusive(), request);
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(context, dimensions);
        Set<Long> requiredItems = new HashSet<>();
        for (Object[] dimension : dimensions) {
            if (dimension[0] != null) {
                requiredItems.add(((Number) dimension[0]).longValue());
            }
        }
        // Giá/đơn vị fallback phải có MD; không bỏ movement do thiếu master rồi trả tồn sai.
        if (!references.getItems().keySet().containsAll(requiredItems)) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
        String catalog;
        try {
            catalog = objectMapper.writeValueAsString(mdCatalog.itemConfigurations(references.getItems().values()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize MD closing valuation configuration", exception);
        }
        boolean allWarehouses = noFilter(request.getWarehouseIds()) && noFilter(request.getWarehouseCodes())
                && noFilter(request.getWarehouseTypes());
        List<Long> warehouseSites = selectedWarehouseSites(context, request, references, allWarehouses);
        List<Row> raw = repository.findClosing(context.getCompanyId(), periodEnd.toExclusive(), request,
                catalog, allWarehouses, warehouseSites);
        Set<Long> categoryIds = new HashSet<>();
        for (Row row : raw) {
            ItemDTO item = row.itemId() == null ? null : references.getItems().get(row.itemId());
            if (item != null) {
                if (item.getGoodsTypeId() != null) {
                    categoryIds.add(item.getGoodsTypeId());
                }
                if (item.getGoodsGroupId() != null) {
                    categoryIds.add(item.getGoodsGroupId());
                }
            }
        }
        Map<Long, CategoryDetailsDTO> categories = mdCatalog.categoriesByIds(context, categoryIds);
        List<Row> source = new ArrayList<>(raw.size());
        for (Row row : raw) {
            Row enriched = enrichRow(row, references, categories);
            if (!Boolean.TRUE.equals(request.getStockOnly()) || enriched.stock()) {
                source.add(enriched);
            }
        }
        List<ClosingInventoryReportRow> allocated = allocate(source, scale);

        // Chỉ lọc theo nhà máy/kho/hàng hóa sau khi đã hoàn tất phân bổ giá trị toàn nhà máy. Nhờ vậy tìm
        // riêng Kho A vẫn dùng đúng giá vốn có tính cả Kho B, Kho C liên quan.
        List<ClosingInventoryReportRow> filtered =
                allocated.stream()
                        .filter(row -> matches(row, request))
                        .sorted(comparator(request))
                        .toList();
        long totalElements = filtered.size();
        int totalPages = ReportPaging.totalPages((int) totalElements, normalizedSize);
        int from = (int) Math.min((long) normalizedPage * normalizedSize, totalElements);
        int to = Math.min(from + normalizedSize, filtered.size());
        return new ClosingInventoryReportResponse(
                periodEnd.dataAsOf(),
                total(filtered, scale),
                filtered.subList(from, to),
                normalizedPage,
                normalizedSize,
                totalElements,
                totalPages
        );
    }

    private boolean noFilter(Collection<?> values) {
        return values == null || values.isEmpty();
    }

    private List<Long> selectedWarehouseSites(RequestContext context, ClosingInventoryReportRequest request,
            MdInventoryCatalog.CatalogReferences references, boolean allWarehouses) {
        if (allWarehouses) {
            return List.of(-1L);
        }
        Map<Long, WarehouseDTO> warehouses = new HashMap<>(references.getWarehouses());
        if (!noFilter(request.getWarehouseIds())) {
            Set<Long> missing = request.getWarehouseIds().stream().filter(Objects::nonNull)
                    .filter(id -> id > 0).collect(Collectors.toSet());
            missing.removeAll(warehouses.keySet());
            warehouses.putAll(mdCatalog.warehousesByIds(context, missing));
        }
        if (!noFilter(request.getWarehouseCodes())) {
            Set<String> codes = request.getWarehouseCodes().stream().filter(Objects::nonNull)
                    .map(String::trim).map(code -> code.toUpperCase(Locale.ROOT)).collect(Collectors.toSet());
            warehouses.values().forEach(warehouse -> codes.remove(warehouse.getCode()));
            mdCatalog.warehousesByCodes(context, codes).values()
                    .forEach(warehouse -> warehouses.put(warehouse.getId(), warehouse));
        }
        List<Long> sites = warehouses.values().stream()
                .filter(warehouse -> contains(request.getWarehouseIds(), warehouse.getId())
                        && containsText(request.getWarehouseCodes(), warehouse.getCode())
                        && containsText(request.getWarehouseTypes(), warehouse.getType()))
                .map(WarehouseDTO::getSiteId).filter(Objects::nonNull).distinct().toList();
        return sites.isEmpty() ? List.of(-1L) : sites;
    }

    private Row enrichRow(Row row, MdInventoryCatalog.CatalogReferences references,
            Map<Long, CategoryDetailsDTO> categories) {
        ItemDTO item = row.itemId() == null ? null : references.getItems().get(row.itemId());
        SiteDTO site = row.siteId() == null ? null : references.getSites().get(row.siteId());
        WarehouseDTO warehouse = row.warehouseId() == null ? null : references.getWarehouses().get(row.warehouseId());
        CategoryDetailsDTO type = item == null || item.getGoodsTypeId() == null ? null : categories.get(item.getGoodsTypeId());
        CategoryDetailsDTO group = item == null || item.getGoodsGroupId() == null ? null : categories.get(item.getGoodsGroupId());
        if (type != null && !"goods-type".equals(type.getType())) {
            type = null;
        }
        if (group != null && !"goods-group".equals(group.getType())) {
            group = null;
        }
        return new Row(
                row.siteId(),
                site == null ? null : site.getCode(),
                site == null ? null : site.getName(),
                row.warehouseId(),
                warehouse == null ? null : warehouse.getCode(),
                warehouse == null ? null : warehouse.getName(),
                warehouse == null ? null : warehouse.getType(),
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
                item != null && Boolean.TRUE.equals(item.getStock()),
                row.unit(),
                row.rawClosingQty(),
                row.rawClosingAmount(),
                row.siteClosingQty(),
                row.siteClosingAmount()
        );
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    public List<ClosingInventoryReportRow> export(
            RequestContext context, ClosingInventoryReportRequest request) {
        return search(context, request, 0, Integer.MAX_VALUE).content();
    }

    // Chọn mốc asOf theo thứ tự ưu tiên của request, chuyển ngày kết thúc sang cuối ngày Việt Nam; fromDate
    // chỉ dùng kiểm tra kỳ.
    private PeriodEnd resolvePeriodEnd(Long cid, ClosingInventoryReportRequest request) {
        // Báo cáo chỉ trả tồn cuối nên fromDate không tham gia công thức; trường này dùng để kiểm tra kỳ hợp
        // lệ. Con số tồn được xác định tại thời điểm cuối của toDate.
        if (request.getFromDate() != null
                && request.getToDate() != null
                && request.getFromDate().isAfter(request.getToDate())) {
            throw new IllegalArgumentException("fromDate must not be after toDate");
        }
        Instant inclusive;
        if (request.getToDate() != null) {
            // Người dùng truyền ngày nên tự mở rộng đến nano cuối cùng của ngày theo giờ Việt Nam.
            inclusive =
                    request.getToDate()
                            .plusDays(1)
                            .atStartOfDay(BUSINESS_ZONE)
                            .minusNanos(1)
                            .toInstant();
        } else if (request.getAsOf() != null) {
            inclusive = request.getAsOf();
        } else {
            java.time.LocalDate selected =
                    request.getToMonth() != null ? request.getToMonth() : request.getFromMonth();
            if (selected == null) selected = repository.latestClosedMonth(cid);
            if (selected == null) return null;
            inclusive =
                    selected.withDayOfMonth(1)
                            .plusMonths(1)
                            .atStartOfDay(BUSINESS_ZONE)
                            .minusNanos(1)
                            .toInstant();
        }
        // SQL dùng điều kiện "< toExclusive" để tránh sai số ở biên và vẫn bao gồm đúng toDate.
        return new PeriodEnd(inclusive, inclusive.plusNanos(1));
    }

    private List<ClosingInventoryReportRow> allocate(
            List<Row> rows, ReportScalePolicy.Scale scale) {
        List<ClosingInventoryReportRow> result = new ArrayList<>();
        // Giá vốn được quản lý ở cấp nhà máy, vì vậy nhóm định giá bắt buộc là: site + item + unit. Không
        // được đưa warehouse vào khóa nhóm này.
        rows.stream()
                .collect(
                        Collectors.groupingBy(
                                row -> new SiteItemUnitKey(row.siteId(), row.itemId(), row.unit()),
                                LinkedHashMap::new,
                                Collectors.toList()))
                .values()
                .forEach(group -> allocateGroup(group, scale, result));
        return result;
    }

    // Phân bổ cả nhóm site+hàng+unit trước filter kho. Làm tròn tiền từng kho rồi dồn phần dư vào kho có
    // lượng khác 0 lớn nhất, giữ tổng tiền site; từ chối lượng âm.
    private void allocateGroup(
            List<Row> group,
            ReportScalePolicy.Scale scale,
            List<ClosingInventoryReportRow> result) {
        Row first = group.get(0);
        boolean average = ApplicationConstants.PricingMethod.isAverage(first.pricingMethod());
        BigDecimal siteQty = first.siteClosingQty();
        BigDecimal siteAmount =
                scale.amount(siteQty.signum() == 0 ? ZERO : first.siteClosingAmount());
        // Tồn âm là lỗi dữ liệu nguồn. Không tự ép về 0 vì sẽ che giấu sai lệch nghiệp vụ.
        if (siteQty.signum() < 0)
            throw new IllegalStateException(
                    "Negative site closing quantity: siteId="
                            + first.siteId()
                            + ", itemId="
                            + first.itemId());
        BigDecimal siteAverage =
                siteQty.signum() == 0 ? ZERO : first.siteClosingAmount().divide(siteQty, MATH);
        List<Pending> pending = new ArrayList<>();
        for (Row row : group) {
            if (row.rawClosingQty().signum() < 0)
                throw new IllegalStateException(
                        "Negative warehouse closing quantity: warehouseId="
                                + row.warehouseId()
                                + ", itemId="
                                + row.itemId());
            BigDecimal amount =
                    row.rawClosingQty().signum() == 0
                            ? ZERO
                            : scale.amount(
                                    average
                                            ? row.rawClosingQty().multiply(siteAverage, MATH)
                                            : row.rawClosingAmount());
            pending.add(new Pending(row, amount));
        }
        if (average) {
            // Công thức WAC theo nhà máy: giá trị kho = số lượng kho * giá bình quân nhà máy. Kho hết hàng
            // luôn có giá trị 0, không giữ lại chênh lệch nhập - xuất riêng của kho.
            BigDecimal allocated =
                    pending.stream().map(Pending::amount).reduce(ZERO, BigDecimal::add);
            // Ví dụ scale tiền=0, site 3 cái/100 tiền, ba kho mỗi kho 1 cái: làm tròn 33+33+33=99.
            // Dư=100-99=1 được cộng vào một kho có lượng lớn nhất: tiền cuối 34+33+33=100 (đồng hạng chọn một kho).
            BigDecimal remainder = siteAmount.subtract(allocated);

            // Làm tròn từng kho có thể sinh phần dư. Dồn phần dư vào kho còn tồn lớn nhất để: SUM(giá trị các
            // kho) = giá trị nhà máy một cách tuyệt đối.
            pending.stream()
                    .filter(value -> value.row().rawClosingQty().signum() > 0)
                    .max(Comparator.comparing(value -> value.row().rawClosingQty()))
                    .ifPresent(value -> value.amount(value.amount().add(remainder)));
        }
        pending.forEach(value -> result.add(toRow(value.row(), value.amount(), scale)));
    }

    private ClosingInventoryReportRow toRow(
            Row row, BigDecimal amount, ReportScalePolicy.Scale scale) {
        BigDecimal qty = scale.quantity(row.rawClosingQty());
        BigDecimal rawAmount = scale.amount(row.rawClosingAmount());
        return new ClosingInventoryReportRow(
                row.siteId(),
                row.siteCode(),
                row.siteName(),
                row.warehouseId(),
                row.warehouseCode(),
                row.warehouseName(),
                row.warehouseType(),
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
                row.unit(),
                qty,
                amount,
                qty.signum() == 0 ? ZERO : scale.amount(amount.divide(qty, MATH)),
                rawAmount,
                amount.subtract(rawAmount)
        );
    }

    private boolean matches(ClosingInventoryReportRow row, InventoryBalanceReportRequest request) {
        return contains(request.getSiteIds(), row.siteId())
                && containsText(request.getSiteCodes(), row.siteCode())
                && contains(request.getWarehouseIds(), row.warehouseId())
                && containsText(request.getWarehouseCodes(), row.warehouseCode())
                && containsText(request.getWarehouseTypes(), row.warehouseType())
                && contains(request.getItemIds(), row.itemId())
                && containsText(request.getItemCodes(), row.itemCode())
                && containsText(request.getItemNames(), row.itemName())
                && contains(request.getGoodsTypeIds(), row.goodsTypeId())
                && containsText(request.getGoodsTypeCodes(), row.goodsTypeCode())
                && contains(request.getGoodsGroupIds(), row.goodsGroupId())
                && containsText(request.getGoodsGroupCodes(), row.goodsGroupCode())
                && containsText(request.getPricingMethods(), row.pricingMethod())
                && containsText(request.getUnits(), row.unit())
                && keyword(row, request.getKeyword());
    }

    private boolean keyword(ClosingInventoryReportRow row, String keyword) {
        if (keyword == null || keyword.isBlank()) return true;
        String value = keyword.toLowerCase(Locale.ROOT);
        return java.util.stream.Stream.of(
                        row.siteCode(),
                        row.siteName(),
                        row.warehouseCode(),
                        row.warehouseName(),
                        row.itemCode(),
                        row.itemName(),
                        row.goodsTypeCode(),
                        row.goodsTypeName(),
                        row.goodsGroupCode(),
                        row.goodsGroupName())
                .filter(Objects::nonNull)
                .anyMatch(text -> text.toLowerCase(Locale.ROOT).contains(value));
    }

    private boolean contains(List<Long> values, Long value) {
        return values == null || values.isEmpty() || values.contains(value);
    }

    private boolean containsText(List<String> values, String value) {
        return values == null
                || values.isEmpty()
                || values.stream()
                        .filter(Objects::nonNull)
                        .anyMatch(expected -> expected.equalsIgnoreCase(value));
    }

    private Comparator<ClosingInventoryReportRow> comparator(
            InventoryBalanceReportRequest request) {
        InventoryBalanceSort sort =
                request.getSortBy() == null ? InventoryBalanceSort.ITEM_CODE : request.getSortBy();
        Comparator<ClosingInventoryReportRow> result =
                switch (sort) {
                    case SITE -> Comparator.comparing(row -> safe(row.siteCode()));
                    case WAREHOUSE -> Comparator.comparing(row -> safe(row.warehouseCode()));
                    case ITEM_NAME -> Comparator.comparing(row -> safe(row.itemName()));
                    case CLOSING_QTY -> Comparator.comparing(ClosingInventoryReportRow::closingQty);
                    case CLOSING_AMOUNT ->
                            Comparator.comparing(ClosingInventoryReportRow::closingAmount);
                    default -> Comparator.comparing(row -> safe(row.itemCode()));
                };
        result = result.thenComparing(row -> safe(row.warehouseCode()));
        return "DESC".equalsIgnoreCase(request.getSortDirection()) ? result.reversed() : result;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private ClosingInventoryReportTotal total(
            List<ClosingInventoryReportRow> rows, ReportScalePolicy.Scale scale) {
        BigDecimal qty =
                rows.stream()
                        .map(ClosingInventoryReportRow::closingQty)
                        .reduce(ZERO, BigDecimal::add);
        BigDecimal amount =
                rows.stream()
                        .map(ClosingInventoryReportRow::closingAmount)
                        .reduce(ZERO, BigDecimal::add);
        Set<String> units =
                rows.stream()
                        .map(ClosingInventoryReportRow::unit)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        return new ClosingInventoryReportTotal(
                scale.quantity(qty),
                scale.amount(amount),
                units.size() == 1 && qty.signum() != 0
                    ? scale.amount(amount.divide(qty, MATH))
                    : null,
                units.size() > 1
        );
    }

    private ClosingInventoryReportResponse empty(java.time.Instant asOf, int page, int size) {
        return new ClosingInventoryReportResponse(
                asOf,
                new ClosingInventoryReportTotal(ZERO, ZERO, null, false),
                List.of(),
                page,
                size,
                0,
                0
        );
    }

    private record SiteItemUnitKey(
            Long siteId,

            Long itemId,

            String unit
    ) {}

    private record PeriodEnd(
            Instant dataAsOf,

            Instant toExclusive
    ) {}

    private static final class Pending {
        private final Row row;
        private BigDecimal amount;

        Pending(Row row, BigDecimal amount) {
            this.row = row;
            this.amount = amount;
        }

        Row row() {
            return row;
        }

        BigDecimal amount() {
            return amount;
        }

        void amount(BigDecimal amount) {
            this.amount = amount;
        }
    }
}
