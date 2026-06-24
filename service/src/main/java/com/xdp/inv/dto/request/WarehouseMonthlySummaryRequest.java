package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.LocalDate;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class WarehouseMonthlySummaryRequest {

    @Schema(description = "Action")
    String action;

    // Dung cho REBUILD_MONTH
    @Schema(description = "Year")
    Integer year;
    @Schema(description = "Month")
    Integer month;

    // Dung cho CALCULATE_BALANCE
    @Schema(description = "From ngày")
    LocalDate fromDate;
    @Schema(description = "To ngày")
    LocalDate toDate;

    public ApplicationConstants.WarehouseMonthlySummaryAction getActionEnum() {
        return ApplicationConstants.WarehouseMonthlySummaryAction.fromValue(action);
    }

}
