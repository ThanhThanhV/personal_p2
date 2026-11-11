package com.xdp.inv.report.item_history.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportResponse;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRow;
import com.xdp.inv.report.item_history.dto.ItemUnitExchange;
import com.xdp.inv.report.item_history.repository.ItemHistoryReportCustomRepository;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

// Lịch sử: gom GR/GI/TRANSFER/SPLIT/MERGE và ADJ; tăng dương, giảm âm, hủy đảo dấu.
// ADJ giữ tham chiếu từng dòng; tiền transaction phân bổ theo lượng lô, không cần join audit.
// Ví dụ ADJ-IN: transaction.total_amount=70, hai lô cùng giao dịch có quantity=2 và 3 (cùng đơn vị).
// Tổng lượng=5; tiền lô 1=70×2/5=28, lô 2=70×3/5=42; cộng lại đúng 70, không thành 140.
// ADJ-OUT tương ứng trả lượng -2/-3, tiền -28/-42; DOCUMENT-CANCEL đảo dấu lần nữa.
// SQL lấy scale công ty (tiền mặc định 0, lượng 3), lọc/sort rồi phân trang.
@Service
@RequiredArgsConstructor
public class ItemHistoryReportServiceV2 {
    private final ItemHistoryReportCustomRepository repository;

    private final MdInventoryCatalog mdCatalog;

    private final ObjectMapper objectMapper;

    // Kiểm tra company/kỳ, chuẩn hóa sort rồi gọi repository với paging yêu cầu. SQL lấy scale công ty và quy
    // đổi hiển thị, gom movement và tính total trước paging; Java dựng response.
    public ItemHistoryReportResponse search(
            RequestContext context,
            ItemHistoryReportRequest request,
            int page,
            int size,
            ItemHistoryReportSort sort,
            String direction) {
        Long cid = context == null ? null : context.getCompanyId();
        if (cid == null || cid <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_history_report_company_required);
        }
        if (request != null
                && request.getFromDate() != null
                && request.getToDate() != null
                && request.getFromDate().isAfter(request.getToDate())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_history_report_invalid_period);
        }
        String normalizedDirection =
                direction == null ? "DESC" : direction.trim().toUpperCase(Locale.ROOT);
        if (!normalizedDirection.equals("ASC") && !normalizedDirection.equals("DESC")) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_history_report_invalid_sort_direction);
        }
        ItemHistoryReportSort normalizedSort =
                sort == null ? ItemHistoryReportSort.TRANSACTION_DATE : sort;
        List<Object[]> dimensions = repository.findDimensions(cid, request);
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(context, dimensions);
        Set<Long> requiredItems = new HashSet<>();
        for (Object[] dimension : dimensions) {
            if (dimension[0] != null) {
                requiredItems.add(((Number) dimension[0]).longValue());
            }
        }
        if (!references.getItems().keySet().containsAll(requiredItems)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        String catalog;
        try {
            catalog = objectMapper.writeValueAsString(Map.of(
                    "items", mdCatalog.itemConfigurations(references.getItems().values()),
                    "sites", references.getSites().values(), "warehouses", references.getWarehouses().values()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize MD item history configuration", exception);
        }
        ItemHistoryReportCustomRepository.Dataset dataset =
                repository.search(cid, request, page, size, normalizedSort, normalizedDirection, catalog);
        Map<Long, List<ItemUnitExchange>> exchanges = exchanges(context, dataset.rows(), references.getItems());
        List<ItemHistoryReportRow> content = new ArrayList<>(dataset.rows().size());
        for (ItemHistoryReportRow row : dataset.rows()) {
            ItemDTO item = row.itemId() == null ? null : references.getItems().get(row.itemId());
            SiteDTO site = row.siteId() == null ? null : references.getSites().get(row.siteId());
            WarehouseDTO warehouse = row.warehouseId() == null ? null : references.getWarehouses().get(row.warehouseId());
            content.add(new ItemHistoryReportRow(
                    row.itemId(),
                    item == null ? null : item.getCode(),
                    item == null ? null : item.getName(),
                    row.siteId(),
                    site == null ? null : site.getCode(),
                    site == null ? null : site.getName(),
                    row.warehouseId(),
                    warehouse == null ? null : warehouse.getCode(),
                    warehouse == null ? null : warehouse.getName(),
                    row.transactionType(),
                    row.lotId(),
                    row.batchNumber(),
                    row.transactionCode(),
                    row.documentNumber(),
                    row.transactionDate(),
                    row.quantity(),
                    row.unitCost(),
                    row.amount(),
                    row.canceled(),
                    row.refCode(),
                    row.refType(),
                    item == null ? null : item.getUnit(),
                    row.exchangeUnit(),
                    row.itemId() == null ? List.of() : exchanges.getOrDefault(row.itemId(), List.of()),
                    row.refHeaderCode(),
                    row.refId(),
                    row.adjustmentType()
            ));
        }
        long totalPages =
                dataset.totalElements() == 0 ? 0 : (dataset.totalElements() + size - 1) / size;
        return new ItemHistoryReportResponse(
                content,
                page,
                size,
                dataset.totalElements(),
                totalPages
        );
    }

    private Map<Long, List<ItemUnitExchange>> exchanges(RequestContext context, List<ItemHistoryReportRow> rows,
            Map<Long, ItemDTO> items) {
        Set<Long> pageItems = new HashSet<>();
        for (ItemHistoryReportRow row : rows) {
            if (row.itemId() != null) {
                pageItems.add(row.itemId());
            }
        }
        List<ItemDTO> selected = pageItems.stream().map(items::get).filter(Objects::nonNull).toList();
        mdCatalog.loadExchanges(context, selected);
        Map<Long, List<ItemUnitExchange>> result = new HashMap<>();
        Comparator<ItemExchangeDTO> order = Comparator.comparing(ItemExchangeDTO::getFromUnit, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ItemExchangeDTO::getToUnit, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ItemExchangeDTO::getId, Comparator.nullsLast(Comparator.naturalOrder()));
        for (ItemDTO item : selected) {
            List<ItemUnitExchange> rules = item.getExchanges() == null ? List.of() : item.getExchanges().stream()
                    .filter(rule -> Integer.valueOf(1).equals(rule.getStatus())).sorted(order)
                    .map(rule -> new ItemUnitExchange(
                            rule.getId(),
                            rule.getFromUnit(),
                            rule.getToUnit(),
                            rule.getRate(),
                            Boolean.TRUE.equals(rule.getLock())
                    ))
                    .toList();
            result.put(item.getId(), rules);
        }
        return result;
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    public List<ItemHistoryReportRow> export(
            RequestContext context,
            ItemHistoryReportRequest request,
            ItemHistoryReportSort sort,
            String direction) {
        return search(context, request, 0, Integer.MAX_VALUE, sort, direction).content();
    }
}
