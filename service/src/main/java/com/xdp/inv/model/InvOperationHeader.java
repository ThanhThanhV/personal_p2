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
@Table(name = "inv_operation_header", indexes = {
        @Index(name = "idx_inv_op_hdr_company", columnList = "companyId"),
        @Index(name = "idx_inv_op_hdr_ref_req", columnList = "companyId, refRequestCode"),
        @Index(name = "idx_inv_op_hdr_code", columnList = "companyId, code")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvOperationHeader extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false, length = 50, unique = true)
    String code;

    @Column(nullable = false, length = 20)
    String type;

    @Column(length = 50)
    String refRequestCode;

    @Column(length = 50)
    String refVoucherCode;

    @Column(length = 50)
    String operatorBy;

}
