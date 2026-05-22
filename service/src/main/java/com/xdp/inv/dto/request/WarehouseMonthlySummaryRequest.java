package com.xdp.inv.dto.request;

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

    String action;

    // Dung cho REBUILD_MONTH
    Integer year;
    Integer month;

    // Dung cho CALCULATE_BALANCE
    LocalDate fromDate;
    LocalDate toDate;

    public ApplicationConstants.WarehouseMonthlySummaryAction getActionEnum() {
        return ApplicationConstants.WarehouseMonthlySummaryAction.fromValue(action);
    }

}
