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
@Table(name = "inv_request_header", indexes = {
        @Index(name = "idx_inv_req_hdr_company", columnList = "companyId"),
        @Index(name = "idx_inv_req_hdr_ref", columnList = "companyId, refType, refCode"),
        @Index(name = "idx_inv_req_hdr_code", columnList = "companyId, code")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvRequestHeader extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false, length = 50, unique = true)
    String code;

    @Column(nullable = false, length = 20)
    String type;

    @Column(nullable = false, length = 20)
    String refType;

    @Column(nullable = false, length = 50)
    String refCode;

}
