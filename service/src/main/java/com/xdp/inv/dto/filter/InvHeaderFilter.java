package com.xdp.inv.dto.filter;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvHeaderFilter {
    private Long companyId;
    private List<Long> warehouseIdList;
    private List<Long> siteIdList;
    private List<Long> itemIdList;
    private List<String> itemNameList;
    private Instant startDate;
    private Instant endDate;
}
