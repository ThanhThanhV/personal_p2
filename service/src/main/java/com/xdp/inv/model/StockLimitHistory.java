package com.xdp.inv.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Snapshot lịch sử chỉ đọc cho báo cáo. Writer JDBC append theo batch, không cập nhật lịch sử cũ. */
@Entity
@Immutable
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Table(name = "stock_limit_history", indexes = {
        @Index(name = "stock_limit_history_company_time_idx", columnList = "company_id, checked_at DESC"),
        @Index(name = "stock_limit_history_item_time_idx", columnList = "company_id, item_code, checked_at DESC")
})
public class StockLimitHistory {
    @Id
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "operation_id", nullable = false)
    private Long operationId;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "document_ids", columnDefinition = "bigint[]", nullable = false)
    private Long[] documentIds;

    @Column(name = "document_code", columnDefinition = "text")
    private String documentCode;

    @Column(nullable = false, length = 20)
    private String action;

    @Column(name = "checked_at", columnDefinition = "timestamptz", nullable = false)
    private Instant checkedAt;

    @Column(name = "checked_by", columnDefinition = "text", nullable = false)
    private String checkedBy;

    @Column(nullable = false, length = 10)
    private String mode;

    @Column(name = "item_code", columnDefinition = "text", nullable = false)
    private String itemCode;

    @Column(columnDefinition = "text", nullable = false)
    private String unit;

    @Column(name = "min_on_hand", columnDefinition = "numeric")
    private BigDecimal minOnHand;

    @Column(name = "max_on_hand", columnDefinition = "numeric")
    private BigDecimal maxOnHand;

    /** Cột legacy chỉ đọc lịch sử cũ; writer v3 không lưu số tồn hoặc số lượng. */
    @Column(name = "on_hand", columnDefinition = "numeric")
    private BigDecimal onHand;

    @Column(columnDefinition = "numeric")
    private BigDecimal quantity;

    @Column(name = "after_quantity", columnDefinition = "numeric")
    private BigDecimal afterQuantity;

    @Column(name = "limit_type", nullable = false, length = 5)
    private String limitType;

    @Column(nullable = false)
    private boolean violated;

    @Column(nullable = false, length = 20)
    private String scope;

    @Column(name = "rule_version", nullable = false)
    private Integer ruleVersion;
}
