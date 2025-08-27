package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.Map;
import java.util.Set;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class StatisticRequest {
    private Long id;
    private String code;
    private String name;
    //kỳ kiểm kê
    private String period;
    //ngày kiểm kê
    private Date fromDate;
    private Date toDate;
    private String description;
    private Map<String, Set<String>> involves;
}
