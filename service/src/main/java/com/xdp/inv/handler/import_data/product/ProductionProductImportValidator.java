package com.xdp.inv.handler.import_data.product;

import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.utils.ProductionInventoryUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.mrp.sdk.api.SharedPrdProdReceiptAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdReceiptCodeReq;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdReceiptDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdReceiptReq;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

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

/** Doi soat import GR-PROD voi item, nha may va so luong con lai cua LSX. */
@Component
@RequiredArgsConstructor
public class ProductionProductImportValidator {

    private static final int BATCH_SIZE = 100;

    private final SharedPrdProdReceiptAPI receiptAPI;

    /** Resolve code sang ID truoc khi InvHeaderService tao Redis lock. */
    public void resolveProductionOrderIdsForLocking(
            RequestContext context,
            List<InvHeaderDTO> headers
    ) {
        resolveByCodes(context, collectTransactions(headers));
    }

    public void validate(
            RequestContext context,
            List<InvHeaderDTO> headers,
            ImportErrors errors
    ) {
        List<InvTransactionDTO> transactions = collectTransactions(headers);
        resolveByCodes(context, transactions);
        List<Line> lines = transactions.stream().map(Line::from).toList();
        lines.forEach(line -> validateRequired(line, errors));
        if (errors.hasError()) {
            return;
        }

        LinkedHashSet<Long> orderIds = lines.stream()
                .map(Line::orderId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, PrdOrdReceiptDTO> byOrder = loadRequirements(context, orderIds).stream()
                .collect(Collectors.toMap(
                        PrdOrdReceiptDTO::getProductionOrderId,
                        Function.identity(),
                        (first, ignored) -> first,
                        LinkedHashMap::new));
        Map<Key, BigDecimal> requested = lines.stream()
                .collect(Collectors.groupingBy(
                        line -> new Key(line.orderId(), line.itemId()),
                        LinkedHashMap::new,
                        Collectors.reducing(BigDecimal.ZERO, Line::quantity, BigDecimal::add)));

        for (Line line : lines) {
            PrdOrdReceiptDTO order = byOrder.get(line.orderId());
            if (order == null || !Objects.equals(order.getProductionOrderCode(), line.orderCode())) {
                errors.addTransaction(
                        line.checkId(), "prdOrdCode",
                        ApplicationConstants.ValidationCode.gr_prod_validate_invalid_production_order,
                        line.orderId(), line.orderCode());
                continue;
            }
            if (!Objects.equals(order.getProductItemId(), line.itemId())) {
                errors.addTransaction(
                        line.checkId(), "itemCode",
                        ApplicationConstants.ValidationCode.gr_prod_validate_item_mismatch,
                        order.getProductionOrderCode(), order.getProductItemCode(),
                        line.itemCode() == null ? line.itemId() : line.itemCode());
                continue;
            }
            if (!ProductionInventoryUtils.sameUnit(order.getProductUnit(), line.baseUnit())) {
                errors.addTransaction(
                        line.checkId(), "unit",
                        ApplicationConstants.ValidationCode.gr_prod_validate_unit_mismatch,
                        order.getProductionOrderCode(), order.getProductUnit(), line.baseUnit());
                continue;
            }
            if (order.getProductionSiteId() == null) {
                errors.addTransaction(
                        line.checkId(), "siteCode",
                        ApplicationConstants.ValidationCode.gr_prod_validate_production_site_required,
                        order.getProductionOrderCode());
                continue;
            }
            if (!Objects.equals(order.getProductionSiteId(), line.siteId())) {
                errors.addTransaction(
                        line.checkId(), "siteCode",
                        ApplicationConstants.ValidationCode.gr_prod_validate_production_site_mismatch,
                        order.getProductionOrderCode(), order.getProductionSiteId(),
                        line.itemCode() == null ? line.itemId() : line.itemCode(),
                        line.siteCode() == null ? line.siteId() : line.siteCode());
            }
        }

        for (Map.Entry<Key, BigDecimal> entry : requested.entrySet()) {
            PrdOrdReceiptDTO order = byOrder.get(entry.getKey().orderId());
            if (order == null || !Objects.equals(order.getProductItemId(), entry.getKey().itemId())) {
                continue;
            }
            BigDecimal available = ProductionInventoryUtils.nonNegative(order.getAvailableQuantity());
            if (entry.getValue().compareTo(available.add(ApplicationConstants.EPSILON)) <= 0) {
                continue;
            }
            lines.stream()
                    .filter(line -> Objects.equals(line.orderId(), entry.getKey().orderId())
                            && Objects.equals(line.itemId(), entry.getKey().itemId()))
                    .forEach(line -> errors.addTransaction(
                            line.checkId(), "quantity",
                            ApplicationConstants.ValidationCode.gr_prod_validate_exceed_available,
                            order.getProductionOrderCode(), order.getProductItemCode(), available));
        }
    }

    private void resolveByCodes(
            RequestContext context,
            List<InvTransactionDTO> transactions
    ) {
        List<String> codes = transactions.stream()
                .filter(value -> value.getPrdOrdId() == null)
                .map(InvTransactionDTO::getPrdOrdCode)
                .filter(StringUtils::hasText)
                .map(ProductionInventoryUtils::normalizeCode)
                .distinct()
                .toList();
        Map<String, PrdOrdReceiptDTO> byCode = new LinkedHashMap<>();
        for (int from = 0; from < codes.size(); from += BATCH_SIZE) {
            int to = Math.min(from + BATCH_SIZE, codes.size());
            List<PrdOrdReceiptDTO> batch = receiptAPI.getOrdersByCodes(
                    context,
                    PrdOrdReceiptCodeReq.builder()
                            .productionOrderCodes(codes.subList(from, to))
                            .build());
            Optional.ofNullable(batch).orElse(List.of()).stream()
                    .filter(Objects::nonNull)
                    .filter(value -> StringUtils.hasText(value.getProductionOrderCode()))
                    .forEach(value -> byCode.put(
                            ProductionInventoryUtils.normalizeCode(value.getProductionOrderCode()), value));
        }
        transactions.stream()
                .filter(value -> value.getPrdOrdId() == null)
                .filter(value -> StringUtils.hasText(value.getPrdOrdCode()))
                .forEach(value -> {
                    PrdOrdReceiptDTO order = byCode.get(
                            ProductionInventoryUtils.normalizeCode(value.getPrdOrdCode()));
                    if (order != null) {
                        value.setPrdOrdId(order.getProductionOrderId());
                        value.setPrdOrdCode(order.getProductionOrderCode());
                    }
                });
    }

    private List<PrdOrdReceiptDTO> loadRequirements(
            RequestContext context,
            LinkedHashSet<Long> orderIds
    ) {
        List<Long> ids = new ArrayList<>(orderIds);
        List<PrdOrdReceiptDTO> result = new ArrayList<>();
        for (int from = 0; from < ids.size(); from += BATCH_SIZE) {
            int to = Math.min(from + BATCH_SIZE, ids.size());
            List<PrdOrdReceiptDTO> batch = receiptAPI.calculateReceipts(
                    context,
                    PrdOrdReceiptReq.builder()
                            .productionOrderIds(ids.subList(from, to))
                            .build());
            result.addAll(Optional.ofNullable(batch).orElse(List.of()));
        }
        return result;
    }

    private void validateRequired(Line line, ImportErrors errors) {
        if (line.orderId() == null || !StringUtils.hasText(line.orderCode())) {
            errors.addTransaction(
                    line.checkId(), "prdOrdCode",
                    ApplicationConstants.ValidationCode.gr_prod_validate_required_production_order);
        }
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
            String baseUnit,
            BigDecimal quantity
    ) {
        static Line from(InvTransactionDTO value) {
            return new Line(
                    value.getCheckId(), value.getPrdOrdId(), value.getPrdOrdCode(),
                    value.getItemId(), value.getItemCode(), value.getSiteId(), value.getSiteCode(),
                    value.getUnitBase(),
                    value.getBaseQuantity() == null ? value.getQuantity() : value.getBaseQuantity());
        }
    }
}
