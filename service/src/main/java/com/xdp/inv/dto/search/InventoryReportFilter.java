package com.xdp.inv.dto.search;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class InventoryReportFilter {
    private String warehouseName;
    private String itemCode;
    private String itemName;
    private LocalDate reportMonth; // Tháng báo cáo
    private String siteId;
    private LocalDate startDate;
    private LocalDate endDate;
    private LocalDateTime fromDate;
    private LocalDateTime toDate;
}
