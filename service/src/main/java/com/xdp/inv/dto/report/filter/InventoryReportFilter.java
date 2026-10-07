package com.xdp.inv.dto.report.filter;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Shared with inventory-report-by-site; keep when removing deprecated report components.
 */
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
    private Instant startDate;
    @Schema(description = "End ngày")
    private Instant endDate;
    @Schema(description = "From ngày")
    private LocalDateTime fromDate;
    @Schema(description = "To ngày")
    private LocalDateTime toDate;

    @Schema(description = "Danh sách id kho hàng")
    private List<Long> warehouseIdList;
    @Schema(description = "Danh sách id vật tư / hàng hóa")
    private List<Long> itemIdList;
    @Schema(description = "Danh sách id nhà máy / chi nhánh")
    private List<Long> siteIdList;
    @Schema(description = "Danh sách tên vật tư / hàng hóa")
    private List<String> itemNameList;

    @Schema(description = "Danh sách mã kho hàng")
    private List<String> warehouseCodes;

    @Schema(description = "Danh sách kỳ báo cáo (yyyyMM, ví dụ: 2026-07)")
    private List<String> periods;
}
