package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WarehouseFlatNode {
    private Long id;
    private String code;
    private String name;
    private String type;
    private Long parentId;
    private String parentCode;
    private Long siteId;
    private String siteCode;
    private String siteName;
    private String maxLocationType;
    private Integer status;
}
