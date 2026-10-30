package com.xdp.inv.model;

import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Type;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Snapshot trước khi bổ sung giá GR-PROD, được EntityScan phát hiện để tạo/nâng cấp schema theo cấu hình tenant.
 * Mapping khớp Flyway 02/03; không kế thừa audit entity chung vì bảng không có status/version/modified_date.
 * ORM chỉ đọc. Use case ghi snapshot và chụp kế toán đúng một lần bằng JDBC trong cùng transaction giá.
 */
@Entity
@Getter
@NoArgsConstructor
@Immutable
@Table(name = "production_cost_snapshot", uniqueConstraints = {
        @UniqueConstraint(name = "uk_production_cost_snapshot_transaction",
                columnNames = {"company_id", "inv_transaction_id"})
}, indexes = {
        @Index(name = "idx_production_cost_snapshot_header", columnList = "company_id,inv_header_id,create_date"),
        @Index(name = "idx_production_cost_snapshot_batch", columnList = "company_id,batch_id")
}, check = {
        @CheckConstraint(name = "ck_production_cost_snapshot_old_cost", constraint = "old_unit_cost IS NULL"),
        @CheckConstraint(name = "ck_production_cost_snapshot_new_cost", constraint = "unit_cost > 0")
})
public class ProductionCostSnapshot {

    @Id
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "batch_id", nullable = false)
    private Long batchId;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "inv_header_id", nullable = false)
    private Long invHeaderId;

    @Column(name = "inv_header_code", nullable = false, length = 50)
    private String invHeaderCode;

    @Column(name = "inv_transaction_id", nullable = false)
    private Long invTransactionId;

    @Column(name = "old_unit_cost", precision = 38, scale = 6)
    private BigDecimal oldUnitCost;

    @Column(name = "old_total_amount", precision = 38, scale = 6)
    private BigDecimal oldTotalAmount;

    @Column(name = "old_header_total_amount", precision = 38, scale = 6)
    private BigDecimal oldHeaderTotalAmount;

    @Column(name = "unit_cost", nullable = false, precision = 38, scale = 6)
    private BigDecimal unitCost;

    @Column(name = "total_amount", nullable = false, precision = 38, scale = 6)
    private BigDecimal totalAmount;

    @Type(JsonType.class)
    @Column(name = "header_snapshot", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> headerSnapshot;

    @Type(JsonType.class)
    @Column(name = "transaction_snapshot", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> transactionSnapshot;

    @Type(JsonType.class)
    @Column(name = "request_snapshot", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> requestSnapshot;

    @Column(name = "create_by", nullable = false, length = 255)
    private String createBy;

    @Column(name = "create_date", nullable = false, columnDefinition = "timestamptz")
    private Instant createDate;

    /** NULL trên snapshot từ API cũ: chưa chụp kế toán, không được diễn giải thành mảng rỗng giả lập. */
    @Type(JsonType.class)
    @Column(name = "accounting_snapshot", columnDefinition = "jsonb")
    private List<Map<String, Object>> accountingSnapshot;

    @Column(name = "accounting_snapshot_by", length = 255)
    private String accountingSnapshotBy;

    @Column(name = "accounting_snapshot_date", columnDefinition = "timestamptz")
    private Instant accountingSnapshotDate;
}
