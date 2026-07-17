package com.xdp.inv.model;

import com.xdp.inv.dto.config.PricingValidationError;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.Collections;
import java.util.List;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class PricingRunError extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    private Long id;

    private Long pricingRunId;

    private Long transactionId;

    private String description;

    @Column(nullable = false)
    private Long itemId;

    @Column(columnDefinition = "TEXT")
    private String errorMessage;


    public static PricingRunError of(PricingRun run, PricingValidationError error) {
        return PricingRunError.builder()
                .pricingRunId(run.getId())
                .transactionId(error.getTransactionId())
                .description(error.getDescription())
                .itemId(error.getItemId())
                .errorMessage(error.getErrorMessage())
                .companyId(run.getCompanyId())
                .build();
    }

    public static List<PricingRunError> fromErrors(
            PricingRun run,
            List<PricingValidationError> errors
    ) {

        if (errors == null || errors.isEmpty()) {
            return Collections.emptyList();
        }

        return errors.stream()
                .map(error -> PricingRunError.of(
                        run,
                        error
                ))
                .toList();
    }
}
