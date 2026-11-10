package com.xdp.inv.report.goods_issue.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportTransaction;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueLotDetail;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportRequest;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportResponse;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportHeader;
import com.xdp.inv.report.goods_issue.repository.GoodsIssueReportRepository;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

// Bảng kê xuất: GI/ADJ-OUT/TRANSFER SOURCE; GI-RET chỉ khi includeReturns=true.
// Phân trang phiếu trước, lấy đủ transaction/lô; gom tiền lô và hạch toán riêng.
// Ví dụ lô xuất quantity=3, unit_cost=120, unit_cost_at_time=100; ba giá trị tiền khác nhau:
// amount=3×120=360; inventoryAmount=3×100=300; costVarianceAmount=360-300=60.
// DOCUMENT-CANCEL trả lượng -3, tiền -360/-300, chênh lệch -60; không cộng thêm 60 vào tiền 360.
// LSX/ref từ transaction; adjustmentType nhận diện điều chỉnh giảm; đối soát sai số 0,000001.
@Service
@RequiredArgsConstructor
public class GoodsIssueReportService {
    private static final Set<String> ISSUE_TRANSACTIONS = Set.of("GI", "ADJ-OUT", "TRANSFER");
    private static final int MAX_PAGE_SIZE = 50;
    private final GoodsIssueReportRepository repository;

    private final MdInventoryCatalog mdCatalog;

    private final ObjectMapper objectMapper;

    // Kiểm tra company, kỳ và paging; chuẩn hóa loại xuất và includeReturns. Repository phân trang phiếu rồi
    // trả đủ transaction/lô/tham chiếu và kết quả đối soát.
    @Transactional(readOnly = true)
    public GoodsIssueReportResponse search(
            RequestContext context, GoodsIssueReportRequest request, int page, int size) {
        companyId(context);
        validatePaging(page, size);
        GoodsIssueReportRequest criteria = normalize(request);
        validatePeriod(criteria);
        GoodsIssueReportRepository.HeaderDataset dataset = query(context, criteria, page, size);
        long totalPages =
                dataset.totalElements() == 0 ? 0 : (dataset.totalElements() + size - 1) / size;
        return new GoodsIssueReportResponse(
                dataset.rows(),
                page,
                size,
                dataset.totalElements(),
                totalPages
        );
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    @Transactional(readOnly = true)
    public List<GoodsIssueReportHeader> export(
            RequestContext context, GoodsIssueReportRequest request) {
        companyId(context);
        GoodsIssueReportRequest criteria = normalize(request);
        validatePeriod(criteria);
        return query(context, criteria, 0, Integer.MAX_VALUE).rows();
    }

    private GoodsIssueReportRepository.HeaderDataset query(RequestContext context,
            GoodsIssueReportRequest request, int page, int size) {
        boolean needsCatalog = !ReportFilterUtils.text(request.getItemCodes()).contains("#")
                || !ReportFilterUtils.ids(request.getGoodsTypeIds()).contains(-1L)
                || !ReportFilterUtils.ids(request.getGoodsGroupIds()).contains(-1L)
                || (request.getKeyword() != null && !request.getKeyword().isBlank());
        MdInventoryCatalog.CatalogReferences references = null;
        String catalog = "{}";
        if (needsCatalog) {
            references = mdCatalog.references(context, repository.findDimensions(context.getCompanyId(), request));
            try {
                // Nhãn MD chỉ đi vào điều kiện chọn phiếu, không trả từ SQL và không join bảng Kho.
                catalog = objectMapper.writeValueAsString(Map.of(
                        "items", mdCatalog.itemConfigurations(references.getItems().values()),
                        "sites", references.getSites().values(), "warehouses", references.getWarehouses().values()));
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException("Cannot serialize MD goods_issue filters", exception);
            }
        }
        GoodsIssueReportRepository.HeaderDataset dataset =
                repository.searchHeaders(context.getCompanyId(), request, page, size, catalog);
        if (dataset.rows().isEmpty()) {
            return dataset;
        }
        Set<Long> itemIds = new HashSet<>();
        List<Object[]> dimensions = new ArrayList<>();
        for (GoodsIssueReportHeader header : dataset.rows()) {
            for (GoodsIssueReportTransaction row : header.transactions()) {
                if (row.itemId() != null) {
                    itemIds.add(row.itemId());
                }
                dimensions.add(new Object[]{row.itemId(), row.siteId(), row.warehouseId(), row.locationId()});
                for (GoodsIssueLotDetail lot : row.lots()) {
                    dimensions.add(new Object[]{null, lot.siteId(), lot.warehouseId(), lot.locationId()});
                }
            }
        }
        if (references == null) {
            // Không lọc master: chỉ nạp MD cho trang đã chọn, gồm cả kho/vị trí của lô và kho nguồn.
            references = mdCatalog.references(context, dimensions);
        }
        Set<Long> categoryIds = new HashSet<>();
        for (Long itemId : itemIds) {
            ItemDTO item = references.getItems().get(itemId);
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
        MdInventoryCatalog.CatalogReferences resolved = references;
        List<GoodsIssueReportHeader> result = new ArrayList<>(dataset.rows().size());
        for (GoodsIssueReportHeader header : dataset.rows()) {
            List<GoodsIssueReportTransaction> transactions = header.transactions().stream()
                    .map(row -> enrichRow(row, resolved, categories))
                    .sorted(Comparator.comparing(GoodsIssueReportTransaction::itemCode, Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparing(GoodsIssueReportTransaction::invTransactionId, Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();
            result.add(new GoodsIssueReportHeader(
                    header.headerId(),
                    header.transaction(),
                    header.transactionType(),
                    header.documentCode(),
                    header.documentNumber(),
                    header.glDocumentNumber(),
                    header.documentDate(),
                    header.description(),
                    header.cancellationDocument(),
                    header.canceledDocumentCode(),
                    header.canceled(),
                    header.transactionCount(),
                    header.totalQuantity(),
                    header.mixedUnits(),
                    header.totalAmount(),
                    transactions,
                    header.adjustmentType()
            ));
        }
        return new GoodsIssueReportRepository.HeaderDataset(result, dataset.totalElements());
    }

    private GoodsIssueReportTransaction enrichRow(GoodsIssueReportTransaction row,
            MdInventoryCatalog.CatalogReferences references,
            Map<Long, CategoryDetailsDTO> categories) {
        ItemDTO item = row.itemId() == null ? null : references.getItems().get(row.itemId());
        CategoryDetailsDTO type = item == null || item.getGoodsTypeId() == null ? null : categories.get(item.getGoodsTypeId());
        CategoryDetailsDTO group = item == null || item.getGoodsGroupId() == null ? null : categories.get(item.getGoodsGroupId());
        if (type != null && !"goods-type".equals(type.getType())) {
            type = null;
        }
        if (group != null && !"goods-group".equals(group.getType())) {
            group = null;
        }
        SiteDTO site = row.siteId() == null ? null : references.getSites().get(row.siteId());
        WarehouseDTO warehouse = row.warehouseId() == null ? null : references.getWarehouses().get(row.warehouseId());
        WarehouseLocationDTO location = row.locationId() == null ? null : references.getLocations().get(row.locationId());
        return new GoodsIssueReportTransaction(
                row.invTransactionId(),
                row.transactionCode(),
                row.pricingMethod(),
                row.itemId(),
                item == null ? null : item.getCode(),
                item == null ? null : item.getName(),
                item == null ? null : item.getGoodsTypeId(),
                type == null ? null : type.getCode(),
                type == null ? null : type.getName(),
                item == null ? null : item.getGoodsGroupId(),
                group == null ? null : group.getCode(),
                group == null ? null : group.getName(),
                row.siteId(),
                site == null ? null : site.getCode(),
                site == null ? null : site.getName(),
                row.warehouseId(),
                warehouse == null ? null : warehouse.getCode(),
                warehouse == null ? null : warehouse.getName(),
                row.locationId(),
                location == null ? null : location.getCode(),
                location == null ? null : location.getName(),
                row.unit(),
                row.requestedQuantity(),
                row.quantity(),
                row.unitCost(),
                row.mixedLotCosts(),
                row.storedAmount(),
                row.amount(),
                row.inventoryAmount(),
                row.costVarianceAmount(),
                row.quantityMatched(),
                row.amountMatched(),
                row.description(),
                row.debitAccounts(),
                row.creditAccounts(),
                row.debitTotal(),
                row.creditTotal(),
                row.accountingStatus(),
                row.accountingBalanced(),
                row.lots().stream().map(lot -> enrichLot(lot, references)).toList(),
                row.prdOrdId(),
                row.prdOrdCode(),
                row.refType(),
                row.refCode(),
                row.refHeaderCode(),
                row.refId()
        );
    }

    private GoodsIssueLotDetail enrichLot(GoodsIssueLotDetail row,
            MdInventoryCatalog.CatalogReferences references) {
        SiteDTO site = row.siteId() == null ? null : references.getSites().get(row.siteId());
        WarehouseDTO warehouse = row.warehouseId() == null ? null : references.getWarehouses().get(row.warehouseId());
        WarehouseLocationDTO location = row.locationId() == null ? null : references.getLocations().get(row.locationId());
        return new GoodsIssueLotDetail(
                row.lotTransactionId(),
                row.lotId(),
                row.lotCode(),
                row.siteId(),
                site == null ? null : site.getCode(),
                site == null ? null : site.getName(),
                row.warehouseId(),
                warehouse == null ? null : warehouse.getCode(),
                warehouse == null ? null : warehouse.getName(),
                row.locationId(),
                location == null ? null : location.getCode(),
                location == null ? null : location.getName(),
                row.unit(),
                row.quantity(),
                row.unitCost(),
                row.originalUnitCost(),
                row.amount(),
                row.inventoryAmount(),
                row.costVarianceAmount()
        );
    }

    private GoodsIssueReportRequest normalize(GoodsIssueReportRequest request) {
        GoodsIssueReportRequest criteria =
                request == null ? new GoodsIssueReportRequest() : request;
        List<String> transactions = criteria.getTransactions();
        if (transactions == null || transactions.isEmpty()) {
            criteria.setTransactions(List.of("GI", "ADJ-OUT", "TRANSFER"));
        } else {
            List<String> normalized =
                    transactions.stream()
                            .filter(Objects::nonNull)
                            .map(value -> value.trim().toUpperCase(Locale.ROOT))
                            .filter(value -> !value.isEmpty())
                            .distinct()
                            .toList();
            if (normalized.isEmpty() || !ISSUE_TRANSACTIONS.containsAll(normalized)) {
                throw invalid();
            }
            criteria.setTransactions(normalized);
        }
        return criteria;
    }

    private void validatePeriod(GoodsIssueReportRequest request) {
        if (request.getFromDocumentDate() != null
                && request.getToDocumentDate() != null
                && request.getFromDocumentDate().isAfter(request.getToDocumentDate()))
            throw invalid();
    }

    private void validatePaging(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) throw invalid();
    }

    private Long companyId(RequestContext context) {
        Long companyId = context == null ? null : context.getCompanyId();
        if (companyId == null || companyId <= 0) throw invalid();
        return companyId;
    }

    private BusinessException invalid() {
        return new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
    }
}
