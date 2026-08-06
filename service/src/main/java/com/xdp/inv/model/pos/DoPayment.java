package com.xdp.inv.model.pos;

import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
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
@Table(name = "do_payment")
public class DoPayment extends PersistableEntity<Long> {
    @Id
    @IdSnowflake
    private Long id;
    private String paymentMethod;
    private Long paymentMethodId;
    @Column(precision = 38, scale = 6)
    private BigDecimal paymentAmt;
    private Long doId;
}
