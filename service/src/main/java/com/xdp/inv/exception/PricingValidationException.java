package com.xdp.inv.exception;

import com.xdp.inv.dto.config.PricingValidationError;
import lombok.Getter;

import java.util.List;

@Getter
public class PricingValidationException extends RuntimeException {

    private final List<PricingValidationError> errors;

    public PricingValidationException(
            List<PricingValidationError> errors
    ) {
        super("Pricing validation failed");
        this.errors = errors;
    }
}
