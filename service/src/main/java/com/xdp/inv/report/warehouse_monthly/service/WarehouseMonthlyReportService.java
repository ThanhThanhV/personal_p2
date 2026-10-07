package com.xdp.inv.report.warehouse_monthly.service;

import com.xdp.inv.report.warehouse_monthly.dto.WarehouseMonthlyReportRow;
import com.xdp.inv.report.warehouse_monthly.dto.WarehouseMonthlyReportSearch;
import com.xdp.inv.report.warehouse_monthly.repository.WarehouseMonthlyReportRepository;
import com.xdp.inv.dto.response.WarehouseMonthlySummaryDataResponse;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.common.ReportNumbers;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

// Kho tháng: chỉ warehouse_monthly_summary closed, không nối realtime; unit luôn là khóa gom.
// Có MONTH trả từng tháng; bỏ MONTH lấy đầu tháng đầu, cộng nhập/xuất, lấy cuối tháng cuối.
// Ví dụ cùng nhóm/unit: tháng 8 đầu 100, nhập 20, xuất 10, cuối 110; tháng 9 đầu 110, nhập 5, xuất 30, cuối 85.
// Bỏ MONTH: đầu=100, nhập=20+5=25, xuất=10+30=40, cuối=85; kiểm tra 100+25-40=85.
// Giữ MONTH trả hai dòng riêng; không cộng đầu 100+110 hay cuối 110+85 thành số dư của cả kỳ.
@Service
@RequiredArgsConstructor
public class WarehouseMonthlyReportService {

    private static final List<Long> EMPTY_ID_FILTER = List.of(-1L);
    private static final List<String> EMPTY_TEXT_FILTER = List.of("#");

    private final WarehouseMonthlySummaryRepo repository;
    private final WarehouseMonthlyReportRepository reportRepository;
    private final ItemRepo itemRepo;
    private final SiteRepo siteRepo;
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final CategoryRepo categoryRepo;
    private final UnitSharedService unitSharedService;
    private final ReportScalePolicy scalePolicy;

    // Chuẩn hóa tháng và groupBy, mặc định tháng closed gần nhất; SQL gom checkpoint và paging. Total lấy từ
    // window count của SQL; Java ánh xạ và bổ sung tên đơn vị theo scale công ty.
    public Page<WarehouseMonthlyReportRow> search(
            RequestContext context, WarehouseMonthlyReportSearch request, Pageable pageable) {
        Long cid = context.getCompanyId();
        if (request == null) {
            throw new IllegalArgumentException("Report payload is required");
        }

        LocalDate fromMonth = request.getFromMonth();
        LocalDate toMonth = request.getToMonth();
        if (fromMonth == null && toMonth == null) {
            LocalDate latestMonth = repository.findLatestClosedMonth(cid);
            fromMonth =
                    latestMonth == null
                            ? LocalDate.now(DateUtils.DEFAULT_ZONE_ID)
                                    .minusMonths(1)
                                    .withDayOfMonth(1)
                            : latestMonth;
            toMonth = fromMonth;
        } else if (fromMonth == null) {
            fromMonth = toMonth;
        } else if (toMonth == null) {
            toMonth = fromMonth;
        }
        fromMonth = fromMonth.withDayOfMonth(1);
        toMonth = toMonth.withDayOfMonth(1);
        if (fromMonth.isAfter(toMonth)) {
            throw new IllegalArgumentException("fromMonth must not be after toMonth");
        }

        EnumSet<GroupDimension> dimensions = dimensions(request.getGroupBy());
        List<Long> siteIds = normalizeIds(request.getSiteIds());
        List<Long> warehouseIds = normalizeIds(request.getWarehouseIds());
        List<String> locationTypes = normalizeText(request.getLocationTypes());
        List<Long> locationIds = normalizeIds(request.getLocationIds());
        List<Long> itemIds = normalizeIds(request.getItemIds());

        List<WarehouseMonthlyReportRepository.Row> result =
                reportRepository.search(
                        cid,
                        fromMonth,
                        toMonth,
                        dimensions.stream().map(Enum::name).toList(),
                        valuesOrSentinel(siteIds),
                        valuesOrSentinel(warehouseIds),
                        textValuesOrSentinel(locationTypes),
                        valuesOrSentinel(locationIds),
                        valuesOrSentinel(itemIds),
                        pageable.isPaged() ? pageable.getPageSize() : Integer.MAX_VALUE,
                        pageable.isPaged() ? pageable.getOffset() : 0L);

        long total =
                result.isEmpty() || result.get(0).totalRows() == null
                        ? 0L
                        : result.get(0).totalRows();
        Map<String, String> unitNames = unitNames(cid);
        ReportScalePolicy.Scale scale = scalePolicy.resolve(context);
        List<WarehouseMonthlyReportRow> rows =
                result.stream().map(value -> toRow(value, unitNames, scale)).toList();
        return new PageImpl<>(rows, pageable, total);
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    public List<WarehouseMonthlyReportRow> export(
            RequestContext context, WarehouseMonthlyReportSearch request) {
        return search(context, request, Pageable.unpaged()).getContent();
    }

    public Page<WarehouseMonthlySummaryDataResponse> enrichData(
            RequestContext context, Page<WarehouseMonthlySummary> page) {
        Long cid = context.getCompanyId();
        Set<Long> siteIds =
                page.getContent().stream()
                        .map(WarehouseMonthlySummary::getSiteId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        Set<Long> warehouseIds =
                page.getContent().stream()
                        .map(WarehouseMonthlySummary::getWarehouseId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        Set<Long> locationIds =
                page.getContent().stream()
                        .map(WarehouseMonthlySummary::getLocationId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        Map<Long, Site> sites =
                siteIds.isEmpty()
                        ? Map.of()
                        : siteRepo.findAllByIdInAndCompanyId(siteIds, cid).stream()
                                .collect(
                                        Collectors.toMap(
                                                Site::getId,
                                                Function.identity(),
                                                (first, ignored) -> first));
        Map<Long, Warehouse> warehouses =
                warehouseIds.isEmpty()
                        ? Map.of()
                        : warehouseRepo.findAllByIdInAndCompanyId(warehouseIds, cid).stream()
                                .collect(
                                        Collectors.toMap(
                                                Warehouse::getId,
                                                Function.identity(),
                                                (first, ignored) -> first));
        Map<Long, WarehouseLocation> locations =
                locationIds.isEmpty()
                        ? Map.of()
                        : warehouseLocationRepo.findAllByIdInAndCompanyId(locationIds, cid).stream()
                                .collect(
                                        Collectors.toMap(
                                                WarehouseLocation::getId,
                                                Function.identity(),
                                                (first, ignored) -> first));
        Set<Long> itemIds =
                page.getContent().stream()
                        .map(WarehouseMonthlySummary::getItemId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        Map<Long, Item> items =
                itemIds.isEmpty()
                        ? Map.of()
                        : itemRepo.findAllByIdInAndCompanyId(itemIds, cid).stream()
                                .collect(
                                        Collectors.toMap(
                                                Item::getId,
                                                Function.identity(),
                                                (first, ignored) -> first));
        Set<Long> categoryIds =
                items.values().stream()
                        .flatMap(
                                item ->
                                        java.util.stream.Stream.of(
                                                item.getGoodsTypeId(), item.getGoodsGroupId()))
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        Map<String, Category> categories =
                categoryIds.isEmpty()
                        ? Map.of()
                        : categoryRepo
                                .findAllByIdInAndCompanyIdAndTypeIn(
                                        categoryIds, cid, List.of("goods-type", "goods-group"))
                                .stream()
                                .collect(
                                        Collectors.toMap(
                                                category ->
                                                        categoryKey(
                                                                category.getId(),
                                                                category.getType()),
                                                Function.identity(),
                                                (first, ignored) -> first));
        Map<String, String> unitNames = unitNames(cid);
        ReportScalePolicy.Scale scale = scalePolicy.resolve(context);
        return page.map(
                value ->
                        scaleDataResponse(
                                toDataResponse(
                                        value,
                                        sites,
                                        warehouses,
                                        locations,
                                        items,
                                        categories,
                                        unitNames),
                                scale));
    }

    private WarehouseMonthlySummaryDataResponse toDataResponse(
            WarehouseMonthlySummary value,
            Map<Long, Site> sites,
            Map<Long, Warehouse> warehouses,
            Map<Long, WarehouseLocation> locations,
            Map<Long, Item> items,
            Map<String, Category> categories,
            Map<String, String> unitNames) {
        Item item = items.get(value.getItemId());
        Site site = value.getSiteId() == null ? null : sites.get(value.getSiteId());
        Warehouse warehouse =
                value.getWarehouseId() == null ? null : warehouses.get(value.getWarehouseId());
        WarehouseLocation location =
                value.getLocationId() == null ? null : locations.get(value.getLocationId());
        Category goodsType =
                item == null ? null : categoryOf(categories, item.getGoodsTypeId(), "goods-type");
        Category goodsGroup =
                item == null ? null : categoryOf(categories, item.getGoodsGroupId(), "goods-group");
        String unit =
                value.getUnit() != null ? value.getUnit() : item == null ? null : item.getUnit();
        return WarehouseMonthlySummaryDataResponse.from(
                value,
                site == null ? null : site.getCode(),
                site == null ? null : site.getName(),
                warehouse == null ? null : warehouse.getCode(),
                warehouse == null ? null : warehouse.getName(),
                warehouse == null ? null : warehouse.getType(),
                location == null ? null : location.getCode(),
                location == null ? null : location.getName(),
                item == null ? null : item.getCode(),
                item == null ? null : item.getName(),
                item == null ? null : item.getGoodsTypeId(),
                goodsType == null ? null : goodsType.getCode(),
                goodsType == null ? null : goodsType.getName(),
                item == null ? null : item.getGoodsGroupId(),
                goodsGroup == null ? null : goodsGroup.getCode(),
                goodsGroup == null ? null : goodsGroup.getName(),
                unit,
                unitNames.get(unit));
    }

    private WarehouseMonthlySummaryDataResponse scaleDataResponse(
            WarehouseMonthlySummaryDataResponse value, ReportScalePolicy.Scale scale) {
        return new WarehouseMonthlySummaryDataResponse(
                value.id(),
                value.companyId(),
                value.monthDate(),
                value.siteId(),
                value.siteCode(),
                value.siteName(),
                value.warehouseId(),
                value.warehouseCode(),
                value.warehouseName(),
                value.warehouseType(),
                value.locationType(),
                value.locationId(),
                value.locationCode(),
                value.locationName(),
                value.itemId(),
                value.itemCode(),
                value.itemName(),
                value.goodsTypeId(),
                value.goodsTypeCode(),
                value.goodsTypeName(),
                value.goodsGroupId(),
                value.goodsGroupCode(),
                value.goodsGroupName(),
                value.unit(),
                value.unitName(),
                scale.quantity(value.openingQty()),
                scale.amount(value.openingAmount()),
                scale.quantity(value.importQty()),
                scale.amount(value.importAmount()),
                scale.quantity(value.exportQty()),
                scale.amount(value.exportAmount()),
                scale.quantity(value.closingQty()),
                scale.amount(value.closingAmount()),
                scale.amount(value.averageCost()),
                value.closed(),
                value.closedDate());
    }

    private Category categoryOf(Map<String, Category> categories, Long id, String type) {
        return id == null ? null : categories.get(categoryKey(id, type));
    }

    private String categoryKey(Long id, String type) {
        return id + "|" + type;
    }

    private WarehouseMonthlyReportRow toRow(
            WarehouseMonthlyReportRepository.Row value,
            Map<String, String> unitNames,
            ReportScalePolicy.Scale scale) {
        return new WarehouseMonthlyReportRow(
                value.monthDate(),
                value.siteId(),
                value.siteCode(),
                value.siteName(),
                value.warehouseId(),
                value.warehouseCode(),
                value.warehouseName(),
                value.warehouseType(),
                value.locationType(),
                value.locationId(),
                value.locationCode(),
                value.locationName(),
                value.itemId(),
                value.itemCode(),
                value.itemName(),
                value.goodsTypeId(),
                value.goodsTypeCode(),
                value.goodsTypeName(),
                value.goodsGroupId(),
                value.goodsGroupCode(),
                value.goodsGroupName(),
                value.unit(),
                unitNames.get(value.unit()),
                scale.quantity(ReportNumbers.decimal(value.openingQty())),
                scale.amount(ReportNumbers.decimal(value.openingAmount())),
                scale.quantity(ReportNumbers.decimal(value.importQty())),
                scale.amount(ReportNumbers.decimal(value.importAmount())),
                scale.quantity(ReportNumbers.decimal(value.exportQty())),
                scale.amount(ReportNumbers.decimal(value.exportAmount())),
                scale.quantity(ReportNumbers.decimal(value.closingQty())),
                scale.amount(ReportNumbers.decimal(value.closingAmount())),
                scale.amount(ReportNumbers.decimal(value.averageCost()))
        );
    }

    private Map<String, String> unitNames(Long cid) {
        try {
            return unitSharedService.getAllUnitInfoByCompany(cid, "all", 1).stream()
                    .filter(unit -> unit.getCode() != null)
                    .collect(
                            Collectors.toMap(
                                    UnitInfo::getCode,
                                    unit ->
                                            unit.getName() == null
                                                    ? unit.getCode()
                                                    : unit.getName(),
                                    (first, ignored) -> first));
        } catch (Exception exception) {
            return Map.of();
        }
    }

    private List<Long> normalizeIds(List<Long> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().filter(Objects::nonNull).distinct().toList();
    }

    private List<String> normalizeText(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> value.toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
    }

    // Danh sách giả giữ cho mệnh đề IN luôn hợp lệ khi bộ lọc tương ứng được tắt.
    private List<Long> valuesOrSentinel(List<Long> values) {
        return values.isEmpty() ? EMPTY_ID_FILTER : values;
    }

    private List<String> textValuesOrSentinel(List<String> values) {
        return values.isEmpty() ? EMPTY_TEXT_FILTER : values;
    }

    private EnumSet<GroupDimension> dimensions(List<String> values) {
        if (values == null || values.isEmpty()) {
            return EnumSet.of(GroupDimension.SITE, GroupDimension.WAREHOUSE, GroupDimension.ITEM);
        }
        EnumSet<GroupDimension> result = EnumSet.noneOf(GroupDimension.class);
        for (String value : values) {
            try {
                result.add(GroupDimension.valueOf(value.trim().toUpperCase(Locale.ROOT)));
            } catch (Exception exception) {
                throw new IllegalArgumentException(
                        "Unsupported groupBy: "
                                + value
                                + ". Allowed: MONTH, SITE, WAREHOUSE, LOCATION, ITEM");
            }
        }
        return result;
    }

    private enum GroupDimension {
        MONTH,
        SITE,
        WAREHOUSE,
        LOCATION,
        ITEM
    }
}
