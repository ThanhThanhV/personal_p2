package com.xdp.inv.wms.operation.model;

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
@Table(name = "wms_task_detail", indexes = {
        @Index(name = "idx_wms_tsk_dtl_task", columnList = "companyId, taskId"),
        @Index(name = "idx_wms_tsk_dtl_item", columnList = "companyId, itemCode")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTaskDetail extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false)
    Long taskId;

    @Column(nullable = false, length = 50)
    String itemCode;

    @Column(length = 100)
    String lotCode;

    @Column(nullable = false, length = 100)
    String fromLocationCode;

    @Column(length = 100)
    String toLocationCode;

    @Column(nullable = false)
    BigDecimal quantity;

    @Column(nullable = false)
    @Builder.Default
    BigDecimal executedQuantity = BigDecimal.ZERO;

    @Column(nullable = false, length = 20)
    String unit;

    @Column(nullable = false, length = 20)
    String state; // NEW, COMPLETED, CANCELLED
}
