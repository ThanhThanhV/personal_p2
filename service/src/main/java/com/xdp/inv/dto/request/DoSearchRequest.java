package com.xdp.inv.dto.request;

import lombok.Data;

import java.util.Date;
import java.util.List;

@Data
public class DoSearchRequest {
    private String search;
    private Date fromDate;
    private Date toDate;
    private List<Long> itemIds;
    private List<Long> invOrganizationIds;
}
