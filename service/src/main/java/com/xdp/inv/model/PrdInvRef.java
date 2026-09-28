package com.xdp.inv.model;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * So tham chieu bat bien giua dong giao dich kho da ghi so va lenh san xuat.
 *
 * <p>Bang nay chi ghi khi chung tu da duyet. Phieu NEW/PENDING van duoc tinh
 * commitment tu {@link InvTransaction}; nho vay ledger khong tro thanh mot
 * ban sao workflow va co the rebuild tu du lieu kho goc.</p>
 */
@Entity
@Table(
        name = "prd_inv_ref",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_prd_inv_ref_transaction",
                columnNames = {"company_id", "inv_transaction_id"}),
        indexes = {
                @Index(name = "idx_prd_inv_ref_order_item",
                        columnList = "company_id, prd_ord_id, item_id, trans_type"),
                @Index(name = "idx_prd_inv_ref_header",
                        columnList = "company_id, inv_header_id"),
                @Index(name = "idx_prd_inv_ref_order_code",
                        columnList = "company_id, prd_ord_code"),
                @Index(name = "idx_prd_inv_ref_date",
                        columnList = "company_id, transaction_date, trans_type")
        })
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class PrdInvRef extends PersistableEntity<Long> {

    public static final String MATERIAL_ISSUE = ApplicationConstants.PrdInvRefFlowType.MATERIAL_ISSUE.getValue();
    public static final String MATERIAL_RETURN = ApplicationConstants.PrdInvRefFlowType.MATERIAL_RETURN.getValue();
    public static final String PRODUCT_RECEIPT = ApplicationConstants.PrdInvRefFlowType.PRODUCT_RECEIPT.getValue();
    public static final String NORMAL = ApplicationConstants.PrdInvRefEntryType.NORMAL.getValue();
    public static final String REVERSAL = ApplicationConstants.PrdInvRefEntryType.REVERSAL.getValue();

    @Id
    private Long id;

    @Column(name = "prd_ord_id", nullable = false)
    private Long prdOrdId;

    @Column(name = "prd_ord_code", nullable = false, length = 50)
    private String prdOrdCode;

    @Column(name = "inv_header_id", nullable = false)
    private Long invHeaderId;

    @Column(name = "inv_header_code", nullable = false, length = 50)
    private String invHeaderCode;

    @Column(name = "inv_transaction_id", nullable = false)
    private Long invTransactionId;

    @Column(name = "trans_type", nullable = false, length = 30)
    private String transType;

    @Column(name = "flow_type", nullable = false, length = 30)
    private String flowType;

    @Column(name = "ref_type", length = 30)
    private String refType;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(nullable = false, precision = 38, scale = 6)
    private BigDecimal quantity;

    @Column(length = 50)
    private String unit;

    @Column(name = "base_quantity", nullable = false, precision = 38, scale = 12)
    private BigDecimal baseQuantity;

    @Column(name = "base_unit", length = 50)
    private String baseUnit;

    @Column(name = "site_id", nullable = false)
    private Long siteId;

    @Column(name = "warehouse_id", nullable = false)
    private Long warehouseId;

    @Column(name = "location_id")
    private Long locationId;

    @Column(name = "lot_id")
    private Long lotId;

    @Column(name = "unit_cost", precision = 38, scale = 6)
    private BigDecimal unitCost;

    @Column(name = "total_amount", precision = 38, scale = 6)
    private BigDecimal totalAmount;

    @Column(name = "entry_type", nullable = false, length = 20)
    private String entryType;

    @Column(name = "entry_sign", nullable = false)
    private Short entrySign;

    @Column(name = "original_ref_id")
    private Long originalRefId;

    @Column(name = "transaction_date")
    private Instant transactionDate;

    @Column(name = "document_date")
    private Instant documentDate;

    @Column(name = "approved_date", nullable = false)
    private Instant approvedDate;

    public static PrdInvRef approved(
            RequestContext context,
            InvHeader header,
            InvTransaction transaction,
            boolean reversal
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime() : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester() : "system";
        BigDecimal baseQuantity = transaction.getBaseQuantity() != null
                ? transaction.getBaseQuantity() : transaction.getQuantity();
        BigDecimal quantity = transaction.getQuantity() != null
                ? transaction.getQuantity() : baseQuantity;

        return PrdInvRef.builder()
                // ID ledger bang ID dong kho de idempotent va doi soat truc tiep.
                .id(transaction.getId())
                .companyId(context.getCompanyId())
                .prdOrdId(transaction.getPrdOrdId())
                .prdOrdCode(transaction.getPrdOrdCode())
                .invHeaderId(header.getId())
                .invHeaderCode(header.getCode())
                .invTransactionId(transaction.getId())
                .transType(header.getTransType())
                .flowType(resolveFlowType(header.getTransType()))
                .refType(header.getRefType())
                .itemId(transaction.getItemId())
                .quantity(quantity)
                .unit(transaction.getUnit())
                .baseQuantity(baseQuantity)
                .baseUnit(transaction.getUnitBase() != null
                        ? transaction.getUnitBase() : transaction.getUnit())
                .siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId())
                .locationId(transaction.getLocationId())
                .lotId(transaction.getLotId())
                .unitCost(transaction.getUnitCost())
                .totalAmount(transaction.getTotalAmount())
                .entryType(reversal ? REVERSAL : NORMAL)
                .entrySign((short) (reversal ? -1 : 1))
                .originalRefId(reversal ? transaction.getRefId() : null)
                .transactionDate(header.getTransDate())
                .documentDate(header.getDocumentDate())
                .approvedDate(now)
                .createBy(requester)
                .updateBy(requester)
                .createDate(now)
                .modifiedDate(now)
                .build();
    }

    private static String resolveFlowType(String transType) {
        return switch (transType) {
            case "GI-MATERIAL" -> MATERIAL_ISSUE;
            case "GR-MATERIAL" -> MATERIAL_RETURN;
            case "GR-PROD" -> PRODUCT_RECEIPT;
            default -> throw new IllegalArgumentException(
                    "Unsupported production inventory type: " + transType);
        };
    }
}
