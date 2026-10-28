package com.xdp.inv.model;

import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Column;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class AverageUpdateHistory  extends PersistableEntity<Long> {

    @Id
    Long id;
    // gia xuat cu
    @Column(precision = 38, scale = 6)
    BigDecimal oldUnitCost;
    // gia trung binh moi
    @Column(precision = 38, scale = 6)
    BigDecimal newUnitCost;
    // amount cu / price cu
    @Column(precision = 38, scale = 6)
    BigDecimal oldTotalAmount;
    // amount moi / price moi
    @Column(precision = 38, scale = 6)
    BigDecimal newTotalAmount;
    // header/transaction
    String type;
    // id header/transaction cu
    Long referenceId;
    // reference code / document number
    String oldReferenceInfo;
    // reference code / document number
    String newReferenceInfo;
    // id header/transaction moi
    Long newEffectiveId;
    // Ap dung ky thay doi nao
    String period;
    // Thay doi tu lan chay nao
    Long pricingRunId;
}
