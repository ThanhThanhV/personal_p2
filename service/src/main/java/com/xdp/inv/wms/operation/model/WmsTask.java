package com.xdp.inv.wms.operation.model;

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
@Table(name = "wms_task", indexes = {
        @Index(name = "idx_wms_tsk_company", columnList = "companyId"),
        @Index(name = "idx_wms_tsk_code", columnList = "companyId, code"),
        @Index(name = "idx_wms_tsk_ref", columnList = "companyId, refType, refCode")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTask extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false, length = 50, unique = true)
    String code;

    @Column(nullable = false, length = 20)
    String taskType; // PUT_AWAY, PICKING, TRANSFER

    @Column(nullable = false, length = 20)
    String refType; // GR, GI, TRN

    @Column(nullable = false, length = 50)
    String refCode;

    @Column(nullable = false, length = 100)
    String warehouseCode;

    @Column(length = 50)
    String operatorId;

    @Column(nullable = false, length = 20)
    String state; // NEW, IN_PROGRESS, COMPLETED, CANCELLED
}
