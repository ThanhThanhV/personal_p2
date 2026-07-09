package com.xdp.scm_inv.sdk.dto.pos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@EqualsAndHashCode(callSuper = true)
public class DoPaymentDTO extends XDPBaseDTO {
    private Long id;
    private Long doId;
    private String paymentMethod;
    private Long paymentMethodId;
    private BigDecimal paymentAmt;
}
