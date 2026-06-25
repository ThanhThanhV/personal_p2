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
@Table(name = "inv_request_line", indexes = {
        @Index(name = "idx_inv_req_line_code", columnList = "companyId, requestCode"),
        @Index(name = "idx_inv_req_line_item", columnList = "companyId, itemCode")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvRequestLine extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(name = "request_code", nullable = false, length = 50)
    String requestCode;

    @Column(nullable = false, length = 50)
    String itemCode;

    @Column(nullable = false)
    Double reqQuantity;

    @Column(nullable = false)
    @Builder.Default
    Double executedQuantity = 0D;

    @Column(nullable = false, length = 20)
    String unit;

    @Column(length = 100)
    String warehouseCode;

    @Column(length = 100)
    String locationCode;

    @Column(length = 100)
    String lotCode;

}
