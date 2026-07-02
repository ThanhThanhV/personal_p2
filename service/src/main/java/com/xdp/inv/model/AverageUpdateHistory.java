package com.xdp.inv.model;

import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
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
    BigDecimal oldUnitCost;
    // gia trung binh moi
    BigDecimal newUnitCost;
    // amount cu
    BigDecimal oldTotalAmount;
    // amount moi
    BigDecimal newTotalAmount;
    // header/transaction
    String type;
    // id header/transaction cu
    Long referenceId;
    // id header/transaction moi
    Long newEffectiveId;
    // Ap dung ky thay doi nao
    String period;
    // Thay doi tu lan chay nao
    Long pricingRunId;
}
