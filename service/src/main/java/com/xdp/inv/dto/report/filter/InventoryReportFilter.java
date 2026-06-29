package com.xdp.inv.dto.report.filter;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryReportFilter {

    @Schema(description = "Kho tên")
    private String warehouseName;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "Tên vật tư / hàng hóa")
    private String itemName;
    @Schema(description = "Vật tư/hàng hóa codes")
    private List<String> itemCodes;
    private LocalDate reportMonth; // Tháng báo cáo
    @Schema(description = "ID nhà máy / chi nhánh")
    private String siteId;
    @Schema(description = "Start ngày")
    private LocalDate startDate;
    @Schema(description = "End ngày")
    private LocalDate endDate;
    @Schema(description = "From ngày")
    private LocalDateTime fromDate;
    @Schema(description = "To ngày")
    private LocalDateTime toDate;

}
