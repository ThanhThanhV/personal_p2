package com.xdp.inv.report.inventory_alert.service;

import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportResponse;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRow;
import com.xdp.inv.report.inventory_alert.repository.InventoryAlertReportRepository;
import com.xdp.inv.report.inventory_alert.repository.InventoryAlertReportRepository.InventoryAlertSourceRow;
import com.xdp.inv.report.common.ReportPaging;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryAlertReportService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final InventoryAlertReportRepository repository;
    private final ReportScalePolicy scalePolicy;

    public InventoryAlertReportResponse search(RequestContext context, InventoryAlertReportRequest request,
                                               int page, int size) {
        validate(context, request);
        int normalizedPage = ReportPaging.page(page);
        int normalizedSize = ReportPaging.size(size);
        Instant dataAsOf = DateUtils.toDate(request.getToDate().plusDays(1));
        List<InventoryAlertSourceRow> sourceRows = repository.snapshot(context.getCompanyId(), dataAsOf, request);
        List<InventoryAlertReportRow> rows = alertRows(sourceRows);

        BigDecimal rawTotalQuantity = rows.stream().map(InventoryAlertReportRow::quantity)
                .reduce(ZERO, BigDecimal::add);
        BigDecimal rawTotalAmount = rows.stream().map(InventoryAlertReportRow::amount)
                .reduce(ZERO, BigDecimal::add);
        ReportScalePolicy.Scale scale = scalePolicy.resolve(context);
        rows = rows.stream().map(row -> round(row, scale)).toList();
        List<InventoryAlertReportRow> content = page(rows, normalizedPage, normalizedSize);
        return new InventoryAlertReportResponse(request.getToDate(), dataAsOf,
                scale.quantity(rawTotalQuantity), scale.amount(rawTotalAmount), content,
                rows.size(), normalizedPage, normalizedSize,
                ReportPaging.totalPages(rows.size(), normalizedSize));
    }

    public List<InventoryAlertReportRow> export(RequestContext context, InventoryAlertReportRequest request) {
        return search(context, request, 0, Integer.MAX_VALUE).content();
    }

    private void validate(RequestContext context, InventoryAlertReportRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inventory_alert_report_company_required);
        }
        if (request == null || request.getToDate() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inventory_alert_report_to_date_required);
        }
    }

    private InventoryAlertReportRow round(InventoryAlertReportRow row, ReportScalePolicy.Scale scale) {
        return new InventoryAlertReportRow(row.no(), row.itemId(), row.itemCode(), row.itemName(),
                row.unit(), row.unitName(), scale.quantity(row.quantity()),
                scale.quantity(row.minimumQuantity()), scale.quantity(row.maximumQuantity()),
                scale.amount(row.amount()));
    }

    private List<InventoryAlertReportRow> alertRows(List<InventoryAlertSourceRow> sourceRows) {
        Map<ItemUnitKey, Aggregate> aggregates = new LinkedHashMap<>();
        for (InventoryAlertSourceRow row : sourceRows) {
            ItemUnitKey key = new ItemUnitKey(row.itemId(), row.unit());
            aggregates.computeIfAbsent(key, ignored -> new Aggregate(row)).add(row.quantity(), row.amount());
        }
        return aggregates.values().stream()
                .filter(Aggregate::isAlert)
                .sorted(Comparator.comparing(Aggregate::itemCode,
                                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(Aggregate::itemId))
                .map(Aggregate::toRow)
                .toList();
    }

    private List<InventoryAlertReportRow> page(List<InventoryAlertReportRow> rows, int page, int size) {
        return ReportPaging.pageWithSequence(rows, page, size, (row, sequence) ->
                new InventoryAlertReportRow(sequence, row.itemId(), row.itemCode(), row.itemName(),
                        row.unit(), row.unitName(), row.quantity(), row.minimumQuantity(),
                        row.maximumQuantity(), row.amount()));
    }

    private record ItemUnitKey(Long itemId, String unit) {
    }

    private static final class Aggregate {
        private final Long itemId;
        private final String itemCode;
        private final String itemName;
        private final String unit;
        private final String unitName;
        private final BigDecimal minimumQuantity;
        private final BigDecimal maximumQuantity;
        private BigDecimal quantity = ZERO;
        private BigDecimal amount = ZERO;

        private Aggregate(InventoryAlertSourceRow row) {
            itemId = row.itemId();
            itemCode = row.itemCode();
            itemName = row.itemName();
            unit = row.unit();
            unitName = row.unit();
            minimumQuantity = row.minimumQuantity() == null ? null : BigDecimal.valueOf(row.minimumQuantity());
            maximumQuantity = row.maximumQuantity() == null ? null : BigDecimal.valueOf(row.maximumQuantity());
        }

        private void add(BigDecimal rowQuantity, BigDecimal rowAmount) {
            quantity = quantity.add(rowQuantity == null ? ZERO : rowQuantity);
            amount = amount.add(rowAmount == null ? ZERO : rowAmount);
        }

        private boolean isAlert() {
            return minimumQuantity != null && quantity.compareTo(minimumQuantity) < 0
                    || maximumQuantity != null && quantity.compareTo(maximumQuantity) > 0;
        }

        private Long itemId() {
            return itemId;
        }

        private String itemCode() {
            return itemCode;
        }

        private InventoryAlertReportRow toRow() {
            return new InventoryAlertReportRow(0, itemId, itemCode, itemName, unit, unitName,
                    quantity, minimumQuantity, maximumQuantity, amount);
        }
    }
}
