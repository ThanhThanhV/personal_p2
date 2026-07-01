package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "inv_ref_usage", indexes = {
        @Index(name = "idx_inv_ref_usage_company", columnList = "companyId"),
        @Index(name = "idx_inv_ref_usage_src", columnList = "companyId, sourceType, sourceLineId"),
        @Index(name = "idx_inv_ref_usage_tgt", columnList = "companyId, targetType, targetLineId"),
        @Index(name = "idx_inv_ref_usage_item", columnList = "companyId, itemCode")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RefUsage extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false, length = 20)
    String sourceType;

    @Column(nullable = false, length = 50)
    String sourceHeaderCode;

    @Column(nullable = false)
    Long sourceLineId;

    @Column(nullable = false, length = 20)
    String targetType;

    @Column(nullable = false, length = 50)
    String targetHeaderCode;

    @Column(nullable = false)
    Long targetLineId; // General target line ID

    Long invTransactionId;

    Long lotTransactionId; // Reference to specific lot transaction, nullable for non-lot/GR processes

    @Column(nullable = false, length = 50)
    String itemCode;

    @Column(nullable = false)
    BigDecimal quantity;

    @Column(nullable = false, length = 20)
    String state; // HOLD, EXECUTED, CANCELLED

}
