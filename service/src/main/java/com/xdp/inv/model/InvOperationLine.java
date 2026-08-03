package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "inv_operation_line", indexes = {
        @Index(name = "idx_inv_op_line_code", columnList = "companyId, operationCode"),
        @Index(name = "idx_inv_op_line_item", columnList = "companyId, itemCode")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvOperationLine extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(name = "operation_code", nullable = false, length = 50)
    String operationCode;

    @Column(nullable = false, length = 50)
    String itemCode;

    @Column(length = 100)
    String fromLocationCode;

    @Column(length = 100)
    String toLocationCode;

    @Column(nullable = false)
    Double targetQuantity;

    @Column(nullable = false)
    @Builder.Default
    Double actualQuantity = 0D;

    @Column(length = 100)
    String lotCode;

}
