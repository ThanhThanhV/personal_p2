package com.xdp.inv.report.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.LocalDate;
import java.util.Set;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Điều kiện chung của báo cáo")
public abstract class BaseReportRequest {

    @Schema(description = "Ngày báo cáo; nếu có thì bỏ qua fromDate và toDate", example = "2026-07-18")
    LocalDate reportDate;

    @Schema(description = "Từ ngày, bao gồm ngày này", example = "2026-07-01")
    LocalDate fromDate;

    @Schema(description = "Đến ngày, bao gồm toàn bộ ngày này", example = "2026-07-31")
    LocalDate toDate;

    @Size(max = 1000)
    @Schema(description = "Các mã nhà máy; bỏ trống để lấy tất cả", example = "[\"SITE-HCM\"]")
    Set<String> siteCodes;

    @Size(max = 1000)
    @Schema(description = "Các mã kho; bỏ trống để lấy tất cả", example = "[\"WH-01\"]")
    Set<String> warehouseCodes;

    @Size(max = 1000)
    @Schema(description = "Các mã hàng hóa; bỏ trống để lấy tất cả", example = "[\"ITEM-001\"]")
    Set<String> itemCodes;
}
