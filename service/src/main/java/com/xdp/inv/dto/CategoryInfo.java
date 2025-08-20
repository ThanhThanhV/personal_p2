package com.xdp.inv.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CategoryInfo {
    private String typeCode;
    private String groupCode;
    private String originCode;


}
