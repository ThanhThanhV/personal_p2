package com.xdp.inv.dto.request;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "Yêu cầu tính tồn đầu kỳ, phát sinh và cuối kỳ theo từng kho/vị trí/hàng hóa")
public class WarehouseMonthlySummaryRequest {

    @Schema(
            description = "Chức năng cần chạy: REBUILD_MONTH = chốt lại một tháng; "
                    + "REBUILD_RANGE = chạy liên tục một dải tháng; CALCULATE_BALANCE = chỉ tính báo cáo theo khoảng ngày",
            allowableValues = {"REBUILD_MONTH", "REBUILD_RANGE", "CALCULATE_BALANCE"},
            example = "REBUILD_RANGE",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    String action;

    // Chỉ dùng cho REBUILD_MONTH.
    @Schema(description = "Năm cần chốt lại, bắt buộc khi action = REBUILD_MONTH", example = "2026")
    Integer year;

    @Schema(description = "Tháng cần chốt lại (1-12), bắt buộc khi action = REBUILD_MONTH", example = "8", minimum = "1", maximum = "12")
    Integer month;

    // Dùng cho REBUILD_RANGE và CALCULATE_BALANCE.
    @Schema(description = "Ngày bắt đầu; REBUILD_RANGE sử dụng tháng chứa ngày này", example = "2025-01-01")
    LocalDate fromDate;

    @Schema(description = "Ngày kết thúc (có bao gồm ngày này); REBUILD_RANGE sử dụng tháng chứa ngày này", example = "2026-08-31")
    LocalDate toDate;

    public ApplicationConstants.WarehouseMonthlySummaryAction getActionEnum() {
        return ApplicationConstants.WarehouseMonthlySummaryAction.fromValue(action);
    }
}
