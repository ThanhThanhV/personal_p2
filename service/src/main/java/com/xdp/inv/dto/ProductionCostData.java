package com.xdp.inv.dto;

import com.xdp.scm_inv.sdk.dto.request.ProductionTransactionCostRequest;

import java.math.BigDecimal;
import java.util.List;

/** Dữ liệu nội bộ dùng chung cho truy vấn và bổ sung giá nhập sản xuất. */
public final class ProductionCostData {

    private ProductionCostData() {
    }

    public record Header(
            Long id,
            String code,
            Long version,
            String transaction,
            String transType,
            Integer status,
            boolean canceled,
            String refType,
            Long productionOrderId,
            String productionOrderCode,
            BigDecimal totalAmount,
            boolean cancellationExists
    ) {
    }

    public record HeaderMatch(
            int requestIndex,
            Long headerId
    ) {
    }

    public record Line(
            Long id,
            Long headerId,
            Long version,
            Long refId,
            String refType,
            Long prdOrdId,
            String prdOrdCode,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalAmount,
            boolean snapshotExists,
            BigDecimal appliedUnitCost,
            BigDecimal appliedTotalAmount,
            String itemCode,
            String itemName,
            String unit,
            Long itemId
    ) {
        public Line(
                Long id, Long headerId, Long version, Long refId, String refType, Long prdOrdId,
                String prdOrdCode, BigDecimal quantity, BigDecimal unitCost, BigDecimal totalAmount,
                boolean snapshotExists, BigDecimal appliedUnitCost, BigDecimal appliedTotalAmount,
                String unit, Long itemId) {
            this(id, headerId, version, refId, refType, prdOrdId, prdOrdCode, quantity, unitCost, totalAmount,
                    snapshotExists, appliedUnitCost, appliedTotalAmount, null, null, unit, itemId);
        }

        public Line withItem(String code, String name) {
            return new Line(id, headerId, version, refId, refType, prdOrdId, prdOrdCode,
                    quantity, unitCost, totalAmount, snapshotExists, appliedUnitCost, appliedTotalAmount,
                    code, name, unit, itemId);
        }
    }

    public record Selector(
            int requestIndex,
            String invHeaderCode,
            Long productionOrderId,
            String productionOrderCode
    ) {
    }

    public record Change(
            Long id,
            Long version,
            Long snapshotId,
            BigDecimal unitCost,
            BigDecimal totalAmount,
            ProductionTransactionCostRequest request
    ) {
    }

    public record Accounting(
            Long id,
            Long transactionId,
            Long version,
            Long lotTransactionId,
            String type,
            String account,
            BigDecimal amount,
            boolean snapshotCaptured
    ) {
    }

    public record AccountingChange(
            Long id,
            Long transactionId,
            Long version,
            BigDecimal amount
    ) {
    }

    public record AccountingPlan(
            List<AccountingChange> snapshots,
            List<AccountingChange> updates
    ) {
    }

    public record SourceRef(
            Long id,
            String type
    ) {
    }
}
