package com.xdp.inv.dto.report.filter;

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

    private String warehouseName;
    private String itemCode;
    private String itemName;
    private List<Long> itemIds;
    private LocalDate reportMonth; // Tháng báo cáo
    private String siteId;
    private LocalDate startDate;
    private LocalDate endDate;
    private LocalDateTime fromDate;
    private LocalDateTime toDate;

}
