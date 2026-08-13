package com.xdp.inv.service.summary;

import com.xdp.inv.dto.report.projection.WarehouseMonthlyReportProjection;
import com.xdp.inv.dto.response.WarehouseMonthlyReportRow;
import com.xdp.inv.dto.search.WarehouseMonthlyReportSearch;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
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
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class WarehouseMonthlyReportService {

    private static final List<Long> EMPTY_ID_FILTER = List.of(-1L);
    private static final List<String> EMPTY_TEXT_FILTER = List.of("#");

    private final WarehouseMonthlySummaryRepo repository;

    public Page<WarehouseMonthlyReportRow> search(
            Long companyId,
            WarehouseMonthlyReportSearch request,
            Pageable pageable
    ) {
        if (request == null) {
            throw new IllegalArgumentException("Report payload is required");
        }

        LocalDate fromMonth = request.getFromMonth();
        LocalDate toMonth = request.getToMonth();
        if (fromMonth == null && toMonth == null) {
            LocalDate latestMonth = repository.findLatestClosedMonth(companyId);
            fromMonth = latestMonth == null
                    ? LocalDate.now().minusMonths(1).withDayOfMonth(1) : latestMonth;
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

        List<WarehouseMonthlyReportProjection> result = repository.report(
                companyId, fromMonth, toMonth,
                dimensions.stream().map(Enum::name).toList(),
                valuesOrSentinel(siteIds),
                valuesOrSentinel(warehouseIds),
                textValuesOrSentinel(locationTypes),
                valuesOrSentinel(locationIds),
                valuesOrSentinel(itemIds),
                pageable.isPaged() ? pageable.getPageSize() : Integer.MAX_VALUE,
                pageable.isPaged() ? pageable.getOffset() : 0L
        );

        long total = result.isEmpty() || result.get(0).getTotalRows() == null
                ? 0L : result.get(0).getTotalRows();
        List<WarehouseMonthlyReportRow> rows = result.stream().map(this::toRow).toList();
        return new PageImpl<>(rows, pageable, total);
    }

    private WarehouseMonthlyReportRow toRow(WarehouseMonthlyReportProjection value) {
        return new WarehouseMonthlyReportRow(
                value.getMonthDate(), value.getSiteId(), value.getWarehouseId(),
                value.getLocationType(), value.getLocationId(), value.getItemId(), value.getUnit(),
                decimal(value.getOpeningQty()), decimal(value.getOpeningAmount()),
                decimal(value.getImportQty()), decimal(value.getImportAmount()),
                decimal(value.getExportQty()), decimal(value.getExportAmount()),
                decimal(value.getClosingQty()), decimal(value.getClosingAmount()),
                decimal(value.getAverageCost())
        );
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

    /* Danh sách giả giữ cho mệnh đề IN luôn hợp lệ khi bộ lọc tương ứng được tắt. */
    private List<Long> valuesOrSentinel(List<Long> values) {
        return values.isEmpty() ? EMPTY_ID_FILTER : values;
    }

    private List<String> textValuesOrSentinel(List<String> values) {
        return values.isEmpty() ? EMPTY_TEXT_FILTER : values;
    }

    private BigDecimal decimal(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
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
                throw new IllegalArgumentException("Unsupported groupBy: " + value
                        + ". Allowed: MONTH, SITE, WAREHOUSE, LOCATION, ITEM");
            }
        }
        return result;
    }

    private enum GroupDimension { MONTH, SITE, WAREHOUSE, LOCATION, ITEM }
}
