package com.xdp.inv.handler.import_data.material;

import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.lib.dto.RequestContext;
import com.xdp.mrp.sdk.api.SharedPrdMatIssueAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdIssueDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdIssueSearch;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReq;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqLineDTO;
import com.xdp.mrp.sdk.dto.inventory.SharedPageDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Doi soat cac dong import vat tu voi lenh san xuat va BOM tren MRP.
 *
 * <p>Validator chay sau khi import da resolve itemId va baseQuantity, nhung
 * truoc khi ghi bat ky header hoac transaction nao vao database.</p>
 */
@Component
@RequiredArgsConstructor
public class ProductionMaterialImportValidator {

    private static final int MAX_ORDERS_PER_REQUEST = 100;

    private final SharedPrdMatIssueAPI prdMatIssueAPI;

    public void validate(
            RequestContext context,
            List<InvHeaderDTO> headers,
            ImportErrors errors,
            boolean goodsReturn
    ) {
        resolveProductionOrderIds(context, headers, errors);
        if (errors.hasError()) {
            return;
        }
        List<Line> lines = collectLines(headers);
        if (lines.isEmpty()) {
            return;
        }

        lines.forEach(line -> validateRequired(line, errors));
        if (errors.hasError()) {
            return;
        }

        LinkedHashSet<Long> orderIds = lines.stream()
                .map(Line::orderId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<PrdOrdMatReqDTO> requirements = loadRequirements(context, orderIds);
        Map<Long, PrdOrdMatReqDTO> byOrder = requirements
                .stream()
                .collect(Collectors.toMap(
                        PrdOrdMatReqDTO::getProductionOrderId,
                        Function.identity(),
                        (left, ignored) -> left,
                        LinkedHashMap::new
                ));

        Map<Key, BigDecimal> requested = lines.stream()
                .collect(Collectors.groupingBy(
                        line -> new Key(line.orderId(), line.itemId()),
                        LinkedHashMap::new,
                        Collectors.reducing(BigDecimal.ZERO, Line::quantity, BigDecimal::add)
                ));

        validateOrderAndBom(lines, byOrder, errors);
        validateQuantities(lines, requested, byOrder, errors, goodsReturn);
    }

    /**
     * Resolve ma LSX truoc khi lay khoa import.
     *
     * <p>Excel lay prdOrdCode lam du lieu chinh nen prdOrdId co the chua co tai
     * thoi diem InvHeaderService tao Redis lock. Method nay tra cuu chinh xac
     * theo batch va gan ID vao payload, de import tay va import Excel cung khoa
     * tren mot productionOrder key.</p>
     */
    public void resolveProductionOrderIdsForLocking(
            RequestContext context,
            List<InvHeaderDTO> headers
    ) {
        resolveProductionOrderIdsByCode(context, collectTransactions(headers));
    }

    /**
     * Import lay ma LSX lam du lieu chinh va resolve ID theo dung chu du lieu MRP.
     * Neu file co gui san ID thi van doi chieu ID-code o buoc validateOrderAndBom.
     */
    private void resolveProductionOrderIds(
            RequestContext context,
            List<InvHeaderDTO> headers,
            ImportErrors errors
    ) {
        List<InvTransactionDTO> transactions = collectTransactions(headers);
        resolveProductionOrderIdsByCode(context, transactions);

        for (InvTransactionDTO transaction : transactions) {
            if (transaction.getPrdOrdId() != null
                    || !StringUtils.hasText(transaction.getPrdOrdCode())) {
                continue;
            }
            String code = transaction.getPrdOrdCode().trim();
            errors.addTransaction(
                    transaction.getCheckId(),
                    "prdOrdCode",
                    ApplicationConstants.ValidationCode.gi_material_validate_invalid_production_order,
                    "-", code
            );
        }
    }

    /** Tra cuu chinh xac nhieu ma LSX, khong dung fuzzy search phan trang. */
    private void resolveProductionOrderIdsByCode(
            RequestContext context,
            List<InvTransactionDTO> transactions
    ) {
        List<String> codes = transactions.stream()
                .filter(transaction -> transaction.getPrdOrdId() == null)
                .map(InvTransactionDTO::getPrdOrdCode)
                .filter(StringUtils::hasText)
                .map(String::trim)
                .map(String::toUpperCase)
                .distinct()
                .toList();
        if (codes.isEmpty()) {
            return;
        }

        Map<String, PrdOrdIssueDTO> resolvedByCode = new LinkedHashMap<>();
        codes.forEach(code -> resolvedByCode.put(
                code, findProductionOrderByCode(context, code)));

        for (InvTransactionDTO transaction : transactions) {
            if (transaction.getPrdOrdId() != null
                    || !StringUtils.hasText(transaction.getPrdOrdCode())) {
                continue;
            }
            PrdOrdIssueDTO order = resolvedByCode.get(
                    transaction.getPrdOrdCode().trim().toUpperCase());
            if (order != null) {
                transaction.setPrdOrdId(order.getProductionOrderId());
                transaction.setPrdOrdCode(order.getProductionOrderCode());
            }
        }
    }

    // SDK hien tai cua Kho chua publish API by-codes, nen tim dung ma tren cac trang ket qua.
    private PrdOrdIssueDTO findProductionOrderByCode(RequestContext context, String code) {
        final int pageSize = 100;
        int pageNumber = 0;
        while (true) {
            SharedPageDTO<PrdOrdIssueDTO> page = prdMatIssueAPI.searchPrdOrders(
                    context,
                    PrdOrdIssueSearch.builder().keyword(code).build(),
                    PageRequest.of(pageNumber, pageSize)
            );
            List<PrdOrdIssueDTO> content = page == null || page.getContent() == null
                    ? List.of() : page.getContent();
            PrdOrdIssueDTO exact = content.stream()
                    .filter(Objects::nonNull)
                    .filter(order -> code.equalsIgnoreCase(order.getProductionOrderCode()))
                    .findFirst()
                    .orElse(null);
            if (exact != null) {
                return exact;
            }
            long total = page == null || page.getTotal() == null
                    ? content.size() : page.getTotal();
            if ((long) (pageNumber + 1) * pageSize >= total || content.isEmpty()) {
                return null;
            }
            pageNumber++;
        }
    }

    /**
     * Goi MRP theo tung nhom toi da 100 order dung voi hop dong API.
     * Mot file import co the chua nhieu phieu nen khong duoc day toan bo ID
     * trong mot request duy nhat.
     */
    private List<PrdOrdMatReqDTO> loadRequirements(
            RequestContext context,
            LinkedHashSet<Long> orderIds
    ) {
        List<Long> ids = new ArrayList<>(orderIds);
        List<PrdOrdMatReqDTO> result = new ArrayList<>();
        for (int fromIndex = 0; fromIndex < ids.size(); fromIndex += MAX_ORDERS_PER_REQUEST) {
            int toIndex = Math.min(fromIndex + MAX_ORDERS_PER_REQUEST, ids.size());
            List<PrdOrdMatReqDTO> batch = prdMatIssueAPI.calculateMatReqs(
                    context,
                    PrdOrdMatReq.builder()
                            .productionOrderIds(ids.subList(fromIndex, toIndex))
                            .build()
            );
            result.addAll(Optional.ofNullable(batch).orElse(List.of()));
        }
        return result;
    }

    private void validateOrderAndBom(
            List<Line> lines,
            Map<Long, PrdOrdMatReqDTO> byOrder,
            ImportErrors errors
    ) {
        for (Line line : lines) {
            PrdOrdMatReqDTO order = byOrder.get(line.orderId());
            if (order == null || !Objects.equals(order.getProductionOrderCode(), line.orderCode())) {
                errors.addTransaction(
                        line.checkId(),
                        "prdOrdId",
                        ApplicationConstants.ValidationCode.gi_material_validate_invalid_production_order,
                        line.orderId(), line.orderCode()
                );
                continue;
            }
            if (order.getProductionSiteId() == null) {
                errors.addTransaction(
                        line.checkId(),
                        "siteCode",
                        ApplicationConstants.ValidationCode.gi_material_validate_production_site_required,
                        order.getProductionOrderCode(), order.getBomId(), order.getBomVersionId()
                );
                continue;
            }
            if (!Objects.equals(order.getProductionSiteId(), line.siteId())) {
                errors.addTransaction(
                        line.checkId(),
                        "siteCode",
                        ApplicationConstants.ValidationCode.gi_material_validate_production_site_mismatch,
                        order.getProductionOrderCode(), order.getProductionSiteId(),
                        line.itemCode() == null ? line.itemId() : line.itemCode(),
                        line.siteCode() == null ? line.siteId() : line.siteCode()
                );
                continue;
            }
            boolean existsInBom = Optional.ofNullable(order.getMaterials())
                    .orElse(List.of())
                    .stream()
                    .anyMatch(material -> Objects.equals(material.getMaterialId(), line.itemId()));
            if (!existsInBom) {
                errors.addTransaction(
                        line.checkId(),
                        "itemCode",
                        ApplicationConstants.ValidationCode.gi_material_validate_item_not_in_bom,
                        order.getProductionOrderCode(),
                        line.itemCode() == null ? line.itemId() : line.itemCode()
                );
            }
        }
    }

    private void validateQuantities(
            List<Line> lines,
            Map<Key, BigDecimal> requested,
            Map<Long, PrdOrdMatReqDTO> byOrder,
            ImportErrors errors,
            boolean goodsReturn
    ) {
        for (Map.Entry<Key, BigDecimal> entry : requested.entrySet()) {
            Key key = entry.getKey();
            PrdOrdMatReqDTO order = byOrder.get(key.orderId());
            if (order == null) {
                continue;
            }
            PrdOrdMatReqLineDTO material = Optional.ofNullable(order.getMaterials())
                    .orElse(List.of())
                    .stream()
                    .filter(value -> Objects.equals(value.getMaterialId(), key.itemId()))
                    .findFirst()
                    .orElse(null);
            if (material == null) {
                continue;
            }
            BigDecimal available = goodsReturn
                    ? nonNegative(material.getReturnableQuantity())
                    : nonNegative(material.getAvailableQuantity());
            if (entry.getValue().compareTo(available.add(ApplicationConstants.EPSILON)) <= 0) {
                continue;
            }
            lines.stream()
                    .filter(line -> Objects.equals(line.orderId(), key.orderId())
                            && Objects.equals(line.itemId(), key.itemId()))
                    .forEach(line -> errors.addTransaction(
                            line.checkId(),
                            "quantity",
                            ApplicationConstants.ValidationCode.gi_material_validate_exceed_available,
                            order.getProductionOrderCode(), material.getMaterialCode(), available
                    ));
        }
    }

    private void validateRequired(Line line, ImportErrors errors) {
        if (line.orderId() == null || !StringUtils.hasText(line.orderCode())) {
            errors.addTransaction(
                    line.checkId(),
                    "prdOrdId",
                    ApplicationConstants.ValidationCode.gi_material_validate_required_production_order
            );
        }
    }

    private List<Line> collectLines(List<InvHeaderDTO> headers) {
        return collectTransactions(headers).stream()
                .map(Line::from)
                .toList();
    }

    private List<InvTransactionDTO> collectTransactions(List<InvHeaderDTO> headers) {
        return Optional.ofNullable(headers).orElse(List.of()).stream()
                .filter(Objects::nonNull)
                .map(InvHeaderDTO::getTransactions)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .filter(Objects::nonNull)
                .toList();
    }

    private BigDecimal nonNegative(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value.max(BigDecimal.ZERO);
    }

    private record Key(Long orderId, Long itemId) {
    }

    private record Line(
            Long checkId,
            Long orderId,
            String orderCode,
            Long itemId,
            String itemCode,
            Long siteId,
            String siteCode,
            BigDecimal quantity
    ) {
        static Line from(InvTransactionDTO transaction) {
            return new Line(
                    transaction.getCheckId(),
                    transaction.getPrdOrdId(),
                    transaction.getPrdOrdCode(),
                    transaction.getItemId(),
                    transaction.getItemCode(),
                    transaction.getSiteId(),
                    transaction.getSiteCode(),
                    transaction.getBaseQuantity() == null
                            ? transaction.getQuantity()
                            : transaction.getBaseQuantity()
            );
        }
    }
}
