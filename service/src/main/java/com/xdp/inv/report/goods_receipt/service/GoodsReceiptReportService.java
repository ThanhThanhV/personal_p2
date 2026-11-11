package com.xdp.inv.report.goods_receipt.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportDetail;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportRequest;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportResponse;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportHeader;
import com.xdp.inv.report.goods_receipt.repository.GoodsReceiptReportRepository;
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

// Bảng kê nhập: GR/ADJ-IN từ transaction; TRANSFER lấy TARGET và tra SOURCE cùng tenant/ref.
// Chọn phiếu có dòng khớp → phân trang phiếu → trả đủ detail và gom hạch toán riêng.
// Ví dụ phiếu nhập P có A: 2 cái/20 tiền và B: 3 cái/45 tiền; lọc hàng A vẫn lấy cả hai dòng P.
// P có tổng lượng=2+3=5 cái, tổng tiền=20+45=65; size=1 nghĩa một phiếu, không phải một detail.
// Nếu B là 3 kg: tổng lượng=null, mixedUnits=true; tổng tiền vẫn 65 (cùng đơn vị tiền).
// LSX/ref lấy transaction nguồn; adjustmentType nhận diện điều chỉnh tăng kiểm kê.
@Service
@RequiredArgsConstructor
public class GoodsReceiptReportService {

    private static final Set<String> RECEIPT_TRANSACTIONS = Set.of("GR", "ADJ-IN", "TRANSFER");
    private static final int MAX_PAGE_SIZE = 50;
    private final GoodsReceiptReportRepository repository;

    private final MdInventoryCatalog mdCatalog;

    private final ObjectMapper objectMapper;

    // Kiểm tra company, kỳ và paging; chuẩn hóa loại nhập GR/ADJ-IN/TRANSFER. Repository phân trang phiếu rồi
    // trả đủ detail và đối soát; totalPages dựa số phiếu, không số dòng.
    @Transactional(readOnly = true)
    public GoodsReceiptReportResponse search(
            RequestContext context, GoodsReceiptReportRequest request, int page, int size) {
        companyId(context);
        validatePaging(page, size);
        GoodsReceiptReportRequest criteria = normalize(request);
        validatePeriod(criteria);
        GoodsReceiptReportRepository.HeaderDataset dataset = query(context, criteria, page, size);
        long totalPages =
                dataset.totalElements() == 0 ? 0 : (dataset.totalElements() + size - 1) / size;
        return new GoodsReceiptReportResponse(
                dataset.rows(),
                page,
                size,
                dataset.totalElements(),
                totalPages
        );
    }

    // Export dùng cùng nguồn và bộ lọc với search, lấy toàn bộ kết quả.
    @Transactional(readOnly = true)
    public List<GoodsReceiptReportHeader> export(
            RequestContext context, GoodsReceiptReportRequest request) {
        companyId(context);
        GoodsReceiptReportRequest criteria = normalize(request);
        validatePeriod(criteria);
        return query(context, criteria, 0, Integer.MAX_VALUE).rows();
    }

    private GoodsReceiptReportRepository.HeaderDataset query(RequestContext context,
            GoodsReceiptReportRequest request, int page, int size) {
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
                throw new IllegalStateException("Cannot serialize MD goods_receipt filters", exception);
            }
        }
        GoodsReceiptReportRepository.HeaderDataset dataset =
                repository.searchHeaders(context.getCompanyId(), request, page, size, catalog);
        if (dataset.rows().isEmpty()) {
            return dataset;
        }
        Set<Long> itemIds = new HashSet<>();
        List<Object[]> dimensions = new ArrayList<>();
        for (GoodsReceiptReportHeader header : dataset.rows()) {
            for (GoodsReceiptReportDetail row : header.details()) {
                if (row.itemId() != null) {
                    itemIds.add(row.itemId());
                }
                dimensions.add(new Object[]{row.itemId(), row.siteId(), row.warehouseId(), row.locationId()});
                dimensions.add(new Object[]{null, null, row.transferWarehouseId(), null});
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
        List<GoodsReceiptReportHeader> result = new ArrayList<>(dataset.rows().size());
        for (GoodsReceiptReportHeader header : dataset.rows()) {
            List<GoodsReceiptReportDetail> details = header.details().stream()
                    .map(row -> enrichRow(row, resolved, categories))
                    .sorted(Comparator.comparing(GoodsReceiptReportDetail::itemCode, Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparing(GoodsReceiptReportDetail::movementId, Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();
            result.add(new GoodsReceiptReportHeader(
                    header.headerId(),
                    header.transaction(),
                    header.documentCode(),
                    header.documentNumber(),
                    header.glDocumentNumber(),
                    header.documentDate(),
                    header.description(),
                    header.cancellationDocument(),
                    header.canceledDocumentCode(),
                    header.canceled(),
                    header.detailCount(),
                    header.totalQuantity(),
                    header.mixedUnits(),
                    header.totalAmount(),
                    details,
                    header.adjustmentType()
            ));
        }
        return new GoodsReceiptReportRepository.HeaderDataset(result, dataset.totalElements());
    }

    private GoodsReceiptReportDetail enrichRow(GoodsReceiptReportDetail row,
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
        WarehouseDTO source = row.transferWarehouseId() == null ? null : references.getWarehouses().get(row.transferWarehouseId());
        return new GoodsReceiptReportDetail(
                row.movementId(),
                row.invTransactionId(),
                row.itemId(),
                item == null ? null : item.getCode(),
                item == null ? null : item.getName(),
                row.siteId(),
                site == null ? null : site.getCode(),
                site == null ? null : site.getName(),
                item == null ? null : item.getGoodsTypeId(),
                type == null ? null : type.getCode(),
                type == null ? null : type.getName(),
                item == null ? null : item.getGoodsGroupId(),
                group == null ? null : group.getCode(),
                group == null ? null : group.getName(),
                row.lotId(),
                row.lotCode(),
                row.unit(),
                row.quantity(),
                row.unitCost(),
                row.amount(),
                row.warehouseId(),
                warehouse == null ? null : warehouse.getCode(),
                warehouse == null ? null : warehouse.getName(),
                row.locationId(),
                location == null ? null : location.getCode(),
                location == null ? null : location.getName(),
                row.transferWarehouseId(),
                source == null ? null : source.getCode(),
                source == null ? null : source.getName(),
                row.description(),
                row.materialAccounts(),
                row.counterpartAccounts(),
                row.accountingStatus(),
                row.accountingBalanced(),
                row.prdOrdId(),
                row.prdOrdCode(),
                row.refType(),
                row.refCode(),
                row.refHeaderCode(),
                row.refId()
        );
    }

    private GoodsReceiptReportRequest normalize(GoodsReceiptReportRequest request) {
        GoodsReceiptReportRequest criteria =
                request == null ? new GoodsReceiptReportRequest() : request;
        List<String> transactions = criteria.getTransactions();
        if (transactions == null || transactions.isEmpty()) {
            criteria.setTransactions(List.of("GR", "ADJ-IN", "TRANSFER"));
        } else {
            List<String> normalized =
                    transactions.stream()
                            .filter(Objects::nonNull)
                            .map(value -> value.trim().toUpperCase(Locale.ROOT))
                            .filter(value -> !value.isEmpty())
                            .distinct()
                            .toList();
            if (normalized.isEmpty() || !RECEIPT_TRANSACTIONS.containsAll(normalized)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
            }
            criteria.setTransactions(normalized);
        }
        return criteria;
    }

    private void validatePeriod(GoodsReceiptReportRequest request) {
        if (request.getFromDocumentDate() != null
                && request.getToDocumentDate() != null
                && request.getFromDocumentDate().isAfter(request.getToDocumentDate())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
    }

    private void validatePaging(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
    }

    private Long companyId(RequestContext context) {
        Long cid = context == null ? null : context.getCompanyId();
        if (cid == null || cid <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        return cid;
    }
}
